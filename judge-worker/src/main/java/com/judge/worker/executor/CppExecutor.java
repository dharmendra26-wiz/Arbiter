package com.judge.worker.executor;

import com.judge.worker.executor.sandbox.DockerRunner;
import com.judge.worker.model.CompileResult;
import com.judge.worker.model.ExecutionResult;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@Component("cpp")
public class CppExecutor implements LanguageExecutor {

    private final com.judge.worker.executor.sandbox.WarmPoolManager poolManager;

    public CppExecutor(com.judge.worker.executor.sandbox.WarmPoolManager poolManager) {
        this.poolManager = poolManager;
    }

    @Override
    public String acquireSandbox() throws Exception {
        return poolManager.acquireCppContainer();
    }

    @Override
    public void releaseSandbox(String sandboxId) {
        poolManager.releaseCppContainer(sandboxId);
    }

    @Override
    public CompileResult compile(String sandboxId, Path sourceFile, Path workDir) {
        try {
            poolManager.copyToContainer(sandboxId, sourceFile);

            List<String> cmd = List.of(
                    "docker", "exec", sandboxId,
                    "sh", "-c",
                    "echo " + DockerRunner.READY_BEACON + "; g++ -O2 -std=c++17 -o /sandbox/solution /sandbox/" + sourceFile.getFileName()
            );
            DockerRunner.RunResult result = DockerRunner.run(cmd, workDir);
            return new CompileResult(result.exitCode(), result.stderr(),
                                     result.containerStartMs(), result.processMs(), result.totalMs());
        } catch (Exception e) {
            return new CompileResult(1, e.getMessage(), 0, 0, 0);
        }
    }

    @Override
    public ExecutionResult execute(String sandboxId, Path workDir, String stdin, int timeLimitMs, int memoryLimitMb) {
        try {
            Path inputFile = workDir.resolve("input.txt");
            java.nio.file.Files.writeString(inputFile, stdin);
            poolManager.copyToContainer(sandboxId, inputFile);

            List<String> cmd = List.of(
                    "docker", "exec", sandboxId,
                    "sh", "-c",
                    "timeout " + (timeLimitMs / 1000) + "s /sandbox/solution < /sandbox/input.txt"
            );

            DockerRunner.RunResult result = DockerRunner.run(cmd, workDir);
            String verdict = classifyVerdict(result.exitCode(), result.stdout(), "");
            return new ExecutionResult(verdict, result.stdout(), result.stderr(),
                                       (int) result.totalMs(),
                                       result.containerStartMs(), result.processMs());

        } catch (Exception e) {
            return new ExecutionResult("RE", "", e.getMessage(), 0, 0, 0);
        }
    }

    private String classifyVerdict(int exitCode, String stdout, String expected) {
        if (exitCode == 124) return "TLE";   // killed by timeout command
        if (exitCode == 137) return "MLE";   // killed by OOM (128 + SIGKILL)
        if (exitCode != 0)   return "RE";    // any other nonzero = runtime error
        return "AC";                         // exit 0 — output comparison comes later
    }
}
