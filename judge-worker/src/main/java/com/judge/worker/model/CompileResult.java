package com.judge.worker.model;

public record CompileResult(int exitCode, String stderr) {
    public boolean isSuccess() {
        return exitCode == 0;
    }
}
