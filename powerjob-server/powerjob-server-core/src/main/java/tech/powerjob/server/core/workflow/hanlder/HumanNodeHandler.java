package tech.powerjob.server.core.workflow.hanlder;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.common.enums.InstanceStatus;
import tech.powerjob.common.enums.WorkflowNodeType;
import tech.powerjob.common.model.PEWorkflowDAG;
import tech.powerjob.server.core.workflow.human.HumanNodeService;
import tech.powerjob.server.core.workflow.human.HumanNodeService.HumanNodeConfig;
import tech.powerjob.server.persistence.remote.model.WorkflowInstanceInfoDO;
import tech.powerjob.server.persistence.remote.repository.WorkflowInstanceInfoRepository;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 人工节点处理器
 * <p>
 * 流程走到人工节点时不派发任何任务，只把节点置为 RUNNING 并保存在 DAG 中，
 * 由业务系统（自定义页面）收集数据后，通过 OpenAPI 提交并驱动流程继续。
 * PowerJob 不保存业务数据，业务库与 PowerJob 库相互独立。
 *
 * @author powerjob-fork
 */
@Slf4j
@Component
public class HumanNodeHandler implements ControlNodeHandler {

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    private final WorkflowInstanceInfoRepository workflowInstanceInfoRepository;

    public HumanNodeHandler(WorkflowInstanceInfoRepository workflowInstanceInfoRepository) {
        this.workflowInstanceInfoRepository = workflowInstanceInfoRepository;
    }

    @Override
    public WorkflowNodeType matchingType() {
        return WorkflowNodeType.HUMAN;
    }

    @Override
    public boolean waitForExternalSignal() {
        return true;
    }

    @Override
    public void handle(PEWorkflowDAG.Node node, PEWorkflowDAG dag, WorkflowInstanceInfoDO wfInstanceInfo) {

        HumanNodeConfig config = HumanNodeConfig.parse(node.getNodeParams());

        // 置为运行中：isReadyNode 会跳过 RUNNING 节点，避免重复触发；下游因上游未完成而保持未就绪
        node.setStatus(InstanceStatus.RUNNING.getV());
        node.setResult(HumanNodeService.RESULT_WAITING_HUMAN);

        wfInstanceInfo.setDag(JSON.toJSONString(dag));
        workflowInstanceInfoRepository.saveAndFlush(wfInstanceInfo);

        log.info("[HumanNodeHandler] workflowInstance({}) node({}/{}) is waiting for human input, pageType={}, pageKey={}, mode={}, assignees={}",
                wfInstanceInfo.getWfInstanceId(), node.getNodeId(), node.getNodeName(),
                config.getPageType(), config.getPageKey(), config.getHandleMode(), config.getAssignees());

        // 可选：通知业务系统即时创建待办，失败不影响流程（业务侧也可通过 OpenAPI 轮询待办）
        notifyBusiness(wfInstanceInfo, node, config);
    }

    private void notifyBusiness(WorkflowInstanceInfoDO wfInstanceInfo, PEWorkflowDAG.Node node, HumanNodeConfig config) {
        String callbackUrl = config.getCallbackUrl();
        if (callbackUrl == null || callbackUrl.trim().isEmpty()) {
            return;
        }
        try {
            JSONObject payload = new JSONObject(true);
            payload.put("wfInstanceId", wfInstanceInfo.getWfInstanceId());
            payload.put("workflowId", wfInstanceInfo.getWorkflowId());
            payload.put("appId", wfInstanceInfo.getAppId());
            payload.put("nodeId", node.getNodeId());
            payload.put("nodeName", node.getNodeName());
            payload.put("title", config.getTitle());
            payload.put("pageType", config.getPageType());
            payload.put("pageKey", config.getPageKey());
            payload.put("handleMode", config.getHandleMode());
            payload.put("assignees", config.getAssignees());
            payload.put("dataKeys", config.getDataKeys());
            payload.put("pageParams", config.getPageParams());

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(callbackUrl))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toJSONString()))
                    .build();

            HTTP_CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .thenAccept(response -> log.info("[HumanNodeHandler] notify {} for node({}), status={}",
                            callbackUrl, node.getNodeId(), response.statusCode()))
                    .exceptionally(e -> {
                        log.warn("[HumanNodeHandler] notify {} for node({}) failed, business side can poll instead.",
                                callbackUrl, node.getNodeId(), e);
                        return null;
                    });
        } catch (Exception e) {
            log.warn("[HumanNodeHandler] build notify request failed, url={}", callbackUrl, e);
        }
    }
}