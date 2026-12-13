package tech.powerjob.server.core.workflow.human;

import com.alibaba.fastjson.JSON;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tech.powerjob.common.enums.InstanceStatus;
import tech.powerjob.common.enums.WorkflowNodeType;
import tech.powerjob.common.exception.PowerJobException;
import tech.powerjob.common.model.PEWorkflowDAG;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 人工节点逻辑测试：或签、会签、驳回、数据回填与校验
 *
 * @author powerjob-fork
 */
class HumanNodeServiceTest {

    private static final Long NODE_ID = 3003L;

    private HumanNodeService humanNodeService;

    private Map<String, String> wfContext;

    private PEWorkflowDAG.Node node;

    @BeforeEach
    void init() {
        humanNodeService = new HumanNodeService();
        wfContext = new HashMap<>(8);
        node = new PEWorkflowDAG.Node();
        node.setNodeId(NODE_ID);
        node.setNodeName("信息填写");
        node.setNodeType(WorkflowNodeType.HUMAN.getCode());
        node.setStatus(InstanceStatus.RUNNING.getV());
    }

    private HumanNodeService.HumanNodeConfig config(HumanNodeService.HandleMode mode, String pageKey, String... assignees) {
        HumanNodeService.HumanNodeConfig config = new HumanNodeService.HumanNodeConfig();
        config.setHandleMode(mode);
        config.setPageKey(pageKey);
        List<String> list = new ArrayList<>();
        for (String a : assignees) {
            list.add(a);
        }
        config.setAssignees(list);
        return config;
    }

    private Map<String, Object> data(String k1, Object v1) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(k1, v1);
        return map;
    }

    @Test
    void testAnyModeFinishWithSingleSubmit() {
        HumanNodeService.SubmitResult result = humanNodeService.submit(wfContext, node,
                config(HumanNodeService.HandleMode.ANY, "deploy-form", "alice", "bob"),
                "alice", true, "填好了", data("version", "1.2.0"));

        assertTrue(result.isFinished());
        assertTrue(result.isApproved());
        Map<String, Object> stored = humanNodeService.fetchNodeData(JSON.toJSONString(wfContext), NODE_ID);
        assertEquals("1.2.0", stored.get("version"));
    }

    @Test
    void testAllModeWaitUntilEveryoneSubmitted() {
        HumanNodeService.HumanNodeConfig config = config(HumanNodeService.HandleMode.ALL, "deploy-form", "alice", "bob");

        HumanNodeService.SubmitResult first = humanNodeService.submit(wfContext, node, config,
                "alice", true, "ok", data("version", "1.2.0"));
        assertFalse(first.isFinished(), "会签场景单人提交不应结束");
        assertEquals(1, first.getSubmittedCount());
        assertEquals(2, first.getRequiredCount());

        HumanNodeService.SubmitResult second = humanNodeService.submit(wfContext, node, config,
                "bob", true, "ok", data("window", "22:00"));
        assertTrue(second.isFinished());
        assertTrue(second.isApproved());
        assertEquals(2, second.getSubmittedCount());

        Map<String, Object> stored = humanNodeService.fetchNodeData(JSON.toJSONString(wfContext), NODE_ID);
        assertEquals("1.2.0", stored.get("version"));
        assertEquals("22:00", stored.get("window"));
    }

    @Test
    void testAllModeRejectFailsFast() {
        HumanNodeService.HumanNodeConfig config = config(HumanNodeService.HandleMode.ALL, "deploy-form", "alice", "bob");
        humanNodeService.submit(wfContext, node, config, "alice", true, "ok", data("version", "1.2.0"));
        HumanNodeService.SubmitResult reject = humanNodeService.submit(wfContext, node, config,
                "bob", false, "版本不对", data("reason", "版本号错误"));

        assertTrue(reject.isFinished());
        assertFalse(reject.isApproved());
        Map<String, Object> stored = humanNodeService.fetchNodeData(JSON.toJSONString(wfContext), NODE_ID);
        assertTrue(stored.isEmpty(), "驳回时不应把数据写入下游上下文");
    }

    @Test
    void testAssignorLimit() {
        HumanNodeService.HumanNodeConfig config = config(HumanNodeService.HandleMode.ANY, "deploy-form", "alice");
        PowerJobException e = assertThrows(PowerJobException.class,
                () -> humanNodeService.submit(wfContext, node, config, "tom", true, "", data("a", "b")));
        assertTrue(e.getMessage().contains("not an assignee"));
    }

    @Test
    void testDuplicateSubmitRejected() {
        HumanNodeService.HumanNodeConfig config = config(HumanNodeService.HandleMode.ALL, "deploy-form", "alice", "bob");
        humanNodeService.submit(wfContext, node, config, "alice", true, "", data("a", "1"));
        PowerJobException e = assertThrows(PowerJobException.class,
                () -> humanNodeService.submit(wfContext, node, config, "alice", true, "", data("a", "2")));
        assertTrue(e.getMessage().contains("already submitted"));
    }

    @Test
    void testSubmitAfterCompleteRejected() {
        HumanNodeService.HumanNodeConfig config = config(HumanNodeService.HandleMode.ANY, "deploy-form", "alice", "bob");
        humanNodeService.submit(wfContext, node, config, "alice", true, "", data("a", "1"));
        PowerJobException e = assertThrows(PowerJobException.class,
                () -> humanNodeService.submit(wfContext, node, config, "bob", true, "", data("a", "2")));
        assertTrue(e.getMessage().contains("already been completed"));
    }

    @Test
    void testNoAssigneeMeansAnyone() {
        HumanNodeService.SubmitResult result = humanNodeService.submit(wfContext, node,
                config(HumanNodeService.HandleMode.ANY, "ops-button"), "anyone", true, "", data("confirmed", true));
        assertTrue(result.isFinished());
        assertTrue(result.isApproved());
    }

    @Test
    void testListWaitingNodes() {
        PEWorkflowDAG dag = new PEWorkflowDAG();
        PEWorkflowDAG.Node running = new PEWorkflowDAG.Node();
        running.setNodeId(1L);
        running.setNodeType(WorkflowNodeType.HUMAN.getCode());
        running.setStatus(InstanceStatus.RUNNING.getV());

        PEWorkflowDAG.Node finished = new PEWorkflowDAG.Node();
        finished.setNodeId(2L);
        finished.setNodeType(WorkflowNodeType.HUMAN.getCode());
        finished.setStatus(InstanceStatus.SUCCEED.getV());

        PEWorkflowDAG.Node job = new PEWorkflowDAG.Node();
        job.setNodeId(3L);
        job.setNodeType(WorkflowNodeType.JOB.getCode());
        job.setStatus(InstanceStatus.RUNNING.getV());

        dag.setNodes(java.util.Arrays.asList(running, finished, job));
        List<PEWorkflowDAG.Node> waiting = humanNodeService.listWaitingNodes(dag);
        assertEquals(1, waiting.size());
        assertEquals(1L, waiting.get(0).getNodeId());
    }

    @Test
    void testParseConfig() {
        HumanNodeService.HumanNodeConfig config = HumanNodeService.HumanNodeConfig.parse(
                "{\"pageType\":\"FORM\",\"pageKey\":\"deploy-form\",\"handleMode\":\"ALL\",\"assignees\":[\"alice\"],\"dataKeys\":[\"version\"],\"title\":\"上线信息\"}");
        assertEquals("FORM", config.getPageType());
        assertEquals("deploy-form", config.getPageKey());
        assertEquals(HumanNodeService.HandleMode.ALL, config.getHandleMode());
        assertEquals(1, config.getAssignees().size());
        assertEquals("上线信息", config.getTitle());

        HumanNodeService.HumanNodeConfig empty = HumanNodeService.HumanNodeConfig.parse(null);
        assertEquals(HumanNodeService.HandleMode.ANY, empty.getHandleMode());
        assertTrue(empty.getAssignees().isEmpty());
    }
}