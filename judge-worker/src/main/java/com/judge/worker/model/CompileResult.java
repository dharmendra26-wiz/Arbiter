package com.judge.worker.model;

public record CompileResult(int exitCode, String stderr,
                            long containerStartMs, long processMs, long totalMs) {
    public boolean isSuccess() {
        return exitCode == 0;
    }
}
