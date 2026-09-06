package com.judge.api_gateway.model;

public record CompileResult(int exitCode, String stderr) {
    public boolean isSuccess() {
        return exitCode == 0;
    }
}