package com.judge.worker.executor;

import com.judge.worker.model.CompileResult;
import com.judge.worker.model.ExecutionResult;

import java.nio.file.Path;

public interface LanguageExecutor {
    CompileResult compile(Path sourceFile, Path workDir);
    ExecutionResult execute(Path workDir, String stdin, int timeLimitMs, int memoryLimitMb);
}
