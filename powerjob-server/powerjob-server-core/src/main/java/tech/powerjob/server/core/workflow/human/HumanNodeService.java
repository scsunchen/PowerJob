package tech.powerjob.server.core.workflow.human;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.TypeReference;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tech.powerjob.common.enums.InstanceStatus;
import tech.powerjob.common.enums.WorkflowNodeType;
import tech.powerjob.common.exception.PowerJobException;
import tech.powerjob.common.model.PEWorkflowDAG;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 人工节点服务
 * <p>
 * 设计前提：PowerJob 与业务系统是两套库。业务数据、页面、处理人关系都在业务库，
 * PowerJob 只负责"流程停在人工节点"这个状态，以及把人填的数据写回工作流上下文（wfContext），
 * 供下游自动化任务读取。因此这里不新增任何数据表，多人会签状态也存在 wfContext 的保留字段里。
 * <p>
 * wfContext 中会写入：
 * <ul>
 *     <li>{@link #CTX_SUBMISSIONS}：所有人工节点的提交记录，key 为 nodeId</li>
 *     <li>{@link #CTX_DATA_PREFIX} + nodeId：该节点最终合并后的业务数据，供下游读取</li>
 * </ul>
 *
 * @author powerjob-fork
 */
@Slf4j
@Service
public class HumanNodeService {

    /**
     * wfContext 中保存人工节点提交记录的保留 key
     */
    public static final String CTX_SUBMISSIONS = "__pj_human_submissions";

    /**
     * wfContext 中保存人工节点最终数据的前缀，完整 key = 前缀 + nodeId
     */
    public static final String CTX_DATA_PREFIX = "__pj_human_data_";

    /**
     * 节点等待人工处理时写入的 result 标记
     */
    public static final String RESULT_WAITING_HUMAN = "WAITING_HUMAN_INPUT";

    /**
     * 节点被人工提交完成后的 result 标记
     */
    public static final String RESULT_HUMAN_COMPLETED = "HUMAN_COMPLETED";

    /**
     * 节点被人工驳回后的 result 标记
     */
    public static final String RESULT_HUMAN_REJECTED = "HUMAN_REJECTED";

    /**
     * 处理模式
     */
    public enum HandleMode {
        /**
         * 或签：任意一人提交即完成
         */
        ANY,
        /**
         * 会签：所有处理人都提交才完成
         */
        ALL,
        ;

        public static HandleMode of(String v) {
            return "ALL".equalsIgnoreCase(v) ? ALL : ANY;
        }
    }

    /**
     * 人工节点配置，存放在 WorkflowNodeInfo.nodeParams 中，同时会随 DAG 一起下发
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class HumanNodeConfig {

        /**
         * 节点标题，仅用于展示
         */
        private String title;

        /**
         * 页面类型：FORM（表单）/ BUTTON（按钮确认）/ CUSTOM（自定义页面）
         */
        private String pageType = "FORM";

        /**
         * 业务系统的页面标识，业务侧据此渲染不同的自定义页面
         */
        private String pageKey;

        /**
         * 可选：节点挂起时回调业务系统的地址，用于即时创建待办
         */
        private String callbackUrl;

        /**
         * 处理模式：ANY / ALL
         */
        private HandleMode handleMode = HandleMode.ANY;

        /**
         * 处理人列表，为空表示不限制
         */
        private List<String> assignees = new ArrayList<>();

        /**
         * 期望业务系统回填的字段名，仅作声明与校验提示
         */
        private List<String> dataKeys = new ArrayList<>();

        /**
         * 页面透传参数
         */
        private Map<String, Object> pageParams = new HashMap<>();

        public static HumanNodeConfig parse(String nodeParams) {
            if (nodeParams == null || nodeParams.trim().isEmpty()) {
                return new HumanNodeConfig();
            }
            HumanNodeConfig config = JSON.parseObject(nodeParams, HumanNodeConfig.class);
            if (config == null) {
                return new HumanNodeConfig();
            }
            if (config.getHandleMode() == null) {
                config.setHandleMode(HandleMode.ANY);
            }
            if (config.getAssignees() == null) {
                config.setAssignees(new ArrayList<>());
            }
            if (config.getDataKeys() == null) {
                config.setDataKeys(new ArrayList<>());
            }
            if (config.getPageParams() == null) {
                config.setPageParams(new HashMap<>());
            }
            if (config.getPageType() == null) {
                config.setPageType("FORM");
            }
            return config;
        }
    }

    /**
     * 提交结果
     */
    @Data
    public static class SubmitResult {
        /**
         * 节点是否已经处理完成（或签一人提交、会签全部提交、或者被驳回）
         */
        private boolean finished;
        /**
         * 完成时是否为"通过"（驳回为 false）
         */
        private boolean approved;
        private String message;
        private int submittedCount;
        private int requiredCount;
    }

    /**
     * 解析工作流上下文
     */
    public Map<String, String> parseContext(String wfContextJson) {
        if (wfContextJson == null || wfContextJson.trim().isEmpty()) {
            return new HashMap<>(8);
        }
        Map<String, String> context = JSON.parseObject(wfContextJson, new TypeReference<HashMap<String, String>>() {
        });
        return context == null ? new HashMap<>(8) : context;
    }

    /**
     * 从 DAG 中找出正在等待人工处理的节点
     */
    public List<PEWorkflowDAG.Node> listWaitingNodes(PEWorkflowDAG dag) {
        List<PEWorkflowDAG.Node> res = new ArrayList<>();
        if (dag == null || dag.getNodes() == null) {
            return res;
        }
        for (PEWorkflowDAG.Node node : dag.getNodes()) {
            if (isWaitingNode(node)) {
                res.add(node);
            }
        }
        return res;
    }

    public boolean isWaitingNode(PEWorkflowDAG.Node node) {
        return node.getNodeType() != null
                && node.getNodeType() == WorkflowNodeType.HUMAN.getCode()
                && node.getStatus() != null
                && node.getStatus() == InstanceStatus.RUNNING.getV();
    }

    /**
     * 提交人工节点的处理结果
     *
     * @param wfContext 工作流上下文，方法内部会修改（调用方负责持久化）
     * @param node      人工节点
     * @param config    节点配置
     * @param operator  操作人
     * @param approved  true=通过 false=驳回
     * @param comment   备注
     * @param data      业务页面填写的数据，可为空
     */
    public SubmitResult submit(Map<String, String> wfContext, PEWorkflowDAG.Node node, HumanNodeConfig config,
                               String operator, boolean approved, String comment, Map<String, Object> data) {

        if (operator == null || operator.trim().isEmpty()) {
            throw new PowerJobException("operator can't be empty!");
        }
        List<String> assignees = config.getAssignees();
        if (assignees != null && !assignees.isEmpty() && !assignees.contains(operator)) {
            throw new PowerJobException("operator[" + operator + "] is not an assignee of this human node!");
        }

        Long nodeId = node.getNodeId();
        JSONObject submissions = loadSubmissions(wfContext);
        JSONObject nodeRecord = submissions.getJSONObject(String.valueOf(nodeId));
        if (nodeRecord == null) {
            nodeRecord = new JSONObject(true);
            nodeRecord.put("status", "WAITING");
            nodeRecord.put("mode", config.getHandleMode().name());
            nodeRecord.put("assignees", config.getAssignees());
            nodeRecord.put("items", new JSONArray());
        }
        if ("COMPLETED".equals(nodeRecord.getString("status"))) {
            throw new PowerJobException("human node[" + nodeId + "] has already been completed!");
        }

        JSONArray items = nodeRecord.getJSONArray("items");
        for (int i = 0; i < items.size(); i++) {
            if (operator.equals(items.getJSONObject(i).getString("operator"))) {
                throw new PowerJobException("operator[" + operator + "] has already submitted this human node!");
            }
        }
        JSONObject item = new JSONObject(true);
        item.put("operator", operator);
        item.put("approved", approved);
        item.put("comment", comment);
        item.put("data", data == null ? new HashMap<String, Object>() : data);
        item.put("time", System.currentTimeMillis());
        items.add(item);

        boolean rejected = false;
        List<String> approvedOperators = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            JSONObject it = items.getJSONObject(i);
            if (Boolean.FALSE.equals(it.getBoolean("approved"))) {
                rejected = true;
            } else {
                approvedOperators.add(it.getString("operator"));
            }
        }
        if (rejected) {
            nodeRecord.put("status", "COMPLETED");
        } else if (config.getHandleMode() == HandleMode.ALL && assignees != null && !assignees.isEmpty()) {
            if (approvedOperators.containsAll(assignees)) {
                nodeRecord.put("status", "COMPLETED");
            }
        } else {
            // 或签，或未配置处理人（不限制）
            nodeRecord.put("status", "COMPLETED");
        }

        submissions.put(String.valueOf(nodeId), nodeRecord);
        wfContext.put(CTX_SUBMISSIONS, submissions.toJSONString());

        SubmitResult result = new SubmitResult();
        result.setApproved(!rejected);
        result.setSubmittedCount(items.size());
        result.setRequiredCount(assignees == null ? 0 : assignees.size());
        boolean completed = "COMPLETED".equals(nodeRecord.getString("status"));
        result.setFinished(completed);

        if (completed && !rejected) {
            // 合并所有人填写的数据，写入下游可见的上下文
            Map<String, Object> merged = new LinkedHashMap<>();
            for (int i = 0; i < items.size(); i++) {
                JSONObject it = items.getJSONObject(i);
                JSONObject d = it.getJSONObject("data");
                if (d != null) {
                    merged.putAll(d);
                }
            }
            wfContext.put(CTX_DATA_PREFIX + nodeId, JSON.toJSONString(merged));
            result.setMessage("人工节点已完成，共 " + items.size() + " 人提交");
        } else if (completed) {
            result.setMessage("人工节点被驳回，操作人：" + operator);
        } else {
            result.setMessage(String.format("已提交，等待其余处理人（%s 模式，%d/%d）",
                    config.getHandleMode(), items.size(), Math.max(config.getAssignees().size(), 1)));
        }

        log.info("[HumanNode] nodeId={}, operator={}, approved={}, finished={}, submitted={}",
                nodeId, operator, approved, result.isFinished(), items.size());
        return result;
    }

    private JSONObject loadSubmissions(Map<String, String> wfContext) {
        String json = wfContext.get(CTX_SUBMISSIONS);
        if (json == null || json.trim().isEmpty()) {
            return new JSONObject(true);
        }
        try {
            JSONObject object = JSON.parseObject(json);
            return object == null ? new JSONObject(true) : object;
        } catch (Exception e) {
            log.warn("[HumanNode] parse submissions failed, reset it.", e);
            return new JSONObject(true);
        }
    }

    /**
     * 读取某个人工节点最终写入的业务数据
     */
    public Map<String, Object> fetchNodeData(String wfContextJson, Long nodeId) {
        Map<String, String> context = parseContext(wfContextJson);
        String json = context.get(CTX_DATA_PREFIX + nodeId);
        if (json == null) {
            return new HashMap<>(8);
        }
        Map<String, Object> map = JSON.parseObject(json, new TypeReference<Map<String, Object>>() {
        });
        return map == null ? new HashMap<>(8) : map;
    }

    /**
     * 读取某个人工节点的提交明细
     */
    public JSONObject fetchNodeSubmissions(String wfContextJson, Long nodeId) {
        Map<String, String> context = parseContext(wfContextJson);
        JSONObject submissions = loadSubmissions(context);
        return submissions.getJSONObject(String.valueOf(nodeId));
    }
}