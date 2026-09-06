package com.judge.worker.executor;

import com.judge.worker.model.CompileResult;
import com.judge.worker.model.ExecutionResult;

import java.nio.file.Path;

public interface LanguageExecutor {
    default String acquireSandbox() throws Exception { return null; }
    default void releaseSandbox(String sandboxId) {}

    CompileResult compile(String sandboxId, Path sourceFile, Path workDir);
    ExecutionResult execute(String sandboxId, Path workDir, String stdin, int timeLimitMs, int memoryLimitMb);
}
