package com.judge.api_gateway.executor;

import com.judge.api_gateway.model.CompileResult;
import com.judge.api_gateway.model.ExecutionResult;

import java.nio.file.Path;

public interface LanguageExecutor {
    CompileResult compile(Path sourceFile, Path workDir);
    ExecutionResult execute(Path workDir, String stdin, int timeLimitMs, int memoryLimitMb);
}