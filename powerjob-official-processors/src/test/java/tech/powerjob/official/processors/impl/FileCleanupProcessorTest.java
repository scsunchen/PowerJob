package tech.powerjob.official.processors.impl;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import tech.powerjob.worker.core.processor.TaskContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.powerjob.official.processors.TestUtils;
import tech.powerjob.worker.core.processor.ProcessResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * test FileCleanupProcessor
 *
 * @author tjq
 * @since 2021/2/1
 */
class FileCleanupProcessorTest {

    @Test
    void testPatternCompile() throws Exception {
        String fileName = "abc.log";
        System.out.println(fileName.matches("[\\s\\S]*log"));
        System.out.println(Pattern.matches("[a-z.0-9]*log", fileName));
    }

    @Test
    void testScriptCompile() throws Exception {
        Pattern compile = Pattern.compile("(shell|python)_[0-9]*\\.(sh|py)");
        String fileNameA = "shell_158671537124147264.sh";
        String fileNameB = "python_158671537124147264.py";
        assertTrue(compile.matcher(fileNameA).matches());
        assertTrue(compile.matcher(fileNameB).matches());
    }

    @Test
    void testProcess() throws Exception {
        JSONObject params = new JSONObject();
        params.put("dirPath", "/Users/tjq/logs");
        params.put("filePattern", "[\\s\\S]*log");
        params.put("retentionTime", 0);
        JSONArray array = new JSONArray();
        array.add(params);

        String paramsStr = array.toJSONString();
        System.out.println(paramsStr);

        TaskContext taskContext = TestUtils.genTaskContext(paramsStr);
        System.out.println(new FileCleanupProcessor().process(taskContext));
    }

    @Test
    void testCleanWorkerScript(@TempDir Path dir) throws Exception {

        // 构造现场：过期的脚本文件应被清理，未过期与非脚本文件应保留
        Path expiredScript = dir.resolve("shell_158671537124147264.sh");
        Path expiredPython = dir.resolve("python_158671537124147265.py");
        Path freshScript = dir.resolve("shell_158671537124147266.sh");
        Path notMatched = dir.resolve("worker.log");

        for (Path p : new Path[]{expiredScript, expiredPython, freshScript, notMatched}) {
            Files.writeString(p, "echo 1");
        }

        FileTime twoDaysAgo = FileTime.from(Instant.now().minus(48, ChronoUnit.HOURS));
        Files.setLastModifiedTime(expiredScript, twoDaysAgo);
        Files.setLastModifiedTime(expiredPython, twoDaysAgo);

        JSONObject params = new JSONObject();
        params.put("dirPath", dir.toAbsolutePath().toString());
        params.put("filePattern", "(shell|python)_[0-9]*\\.(sh|py)");
        params.put("retentionTime", 24);
        JSONArray array = new JSONArray();
        array.add(params);

        TaskContext taskContext = TestUtils.genTaskContext(array.toJSONString());
        ProcessResult result = new FileCleanupProcessor().process(taskContext);

        assertTrue(result.isSuccess(), result.getMsg());
        assertFalse(Files.exists(expiredScript), "过期脚本文件应被清理");
        assertFalse(Files.exists(expiredPython), "过期 python 脚本应被清理");
        assertTrue(Files.exists(freshScript), "未过期的脚本文件不应被清理");
        assertTrue(Files.exists(notMatched), "文件名不匹配的文件不应被清理");
    }
}