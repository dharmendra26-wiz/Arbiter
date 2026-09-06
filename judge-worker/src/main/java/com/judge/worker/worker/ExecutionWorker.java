package com.judge.worker.worker;

import com.judge.common.entity.Submission;
import com.judge.common.entity.TestCase;
import com.judge.worker.executor.LanguageExecutor;
import com.judge.worker.model.CompileResult;
import com.judge.worker.model.ExecutionResult;
import com.judge.common.repository.SubmissionRepository;
import com.judge.common.repository.TestCaseRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class ExecutionWorker {

    private final StringRedisTemplate redisTemplate;
    private final SubmissionRepository repository;
    private final TestCaseRepository testCaseRepository; // NEW
    private final Map<String, LanguageExecutor> executors;

    private final ExecutorService executorService = Executors.newSingleThreadExecutor();

    public ExecutionWorker(StringRedisTemplate redisTemplate,
                           SubmissionRepository repository,
                           TestCaseRepository testCaseRepository, // NEW
                           Map<String, LanguageExecutor> executors) {
        this.redisTemplate = redisTemplate;
        this.repository = repository;
        this.testCaseRepository = testCaseRepository;
        this.executors = executors;
    }

    @PostConstruct
    public void startWorker() {
        executorService.submit(this::listenLoop);
    }

    private void listenLoop() {
        while (true) {
            try {
                String jobIdStr = redisTemplate.opsForList()
                        .rightPop("submission_queue", Duration.ofSeconds(5));
                if (jobIdStr != null) {
                    processJob(Long.parseLong(jobIdStr));
                }
            } catch (Exception e) {
                e.printStackTrace();
                try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
            }
        }
    }

    private void processJob(Long submissionId) {
        Submission submission = repository.findById(submissionId).orElse(null);
        if (submission == null) return;

        submission.setStatus("COMPILING");
        repository.save(submission);

        LanguageExecutor executor = executors.get(submission.getLanguage());
        if (executor == null) {
            updateResult(submission, "Error", "", "Unsupported language");
            return;
        }

        Path workDir = null;
        String sandboxId = null;
        try {
            sandboxId = executor.acquireSandbox();
            String runId = UUID.randomUUID().toString();
            workDir = Files.createTempDirectory("submission-" + runId);

            String filename = submission.getLanguage().equals("cpp") ? "solution.cpp" : "Solution.java";
            Path sourceFile = workDir.resolve(filename);
            Files.writeString(sourceFile, submission.getSourceCode());

            long jobStart = System.currentTimeMillis();

            CompileResult compileResult = executor.compile(sandboxId, sourceFile, workDir);
            if (!compileResult.isSuccess()) {
                updateResult(submission, "CE", "", compileResult.stderr());
                return;
            }

            submission.setStatus("RUNNING");
            repository.save(submission);

            List<TestCase> testCases = testCaseRepository.findByProblemId(1L);

            if (testCases.isEmpty()) {
                updateResult(submission, "Error", "", "No test cases found for problem.");
                return;
            }

            long totalExecContainerMs = 0;
            long totalExecProcessMs   = 0;

            for (TestCase tc : testCases) {
                ExecutionResult result = executor.execute(sandboxId, workDir, tc.getInputData(), 2000, 256);

                totalExecContainerMs += result.containerStartMs();
                totalExecProcessMs   += result.processMs();

                if (!result.verdict().equals("AC")) {
                    updateResult(submission, result.verdict(), result.stdout(), result.stderr());
                    logTiming(submissionId, submission.getLanguage(),
                              compileResult, totalExecContainerMs, totalExecProcessMs,
                              System.currentTimeMillis() - jobStart, result.verdict());
                    return;
                }

                String actualOutput   = result.stdout().trim();
                String expectedOutput = tc.getExpectedOutput().trim();

                if (!actualOutput.equals(expectedOutput)) {
                    String waMessage = "Expected: " + expectedOutput + "\nGot: " + actualOutput;
                    updateResult(submission, "WA", result.stdout(), waMessage);
                    logTiming(submissionId, submission.getLanguage(),
                              compileResult, totalExecContainerMs, totalExecProcessMs,
                              System.currentTimeMillis() - jobStart, "WA");
                    return;
                }
            }

            updateResult(submission, "AC", "Passed all " + testCases.size() + " test cases!", "");
            logTiming(submissionId, submission.getLanguage(),
                      compileResult, totalExecContainerMs, totalExecProcessMs,
                      System.currentTimeMillis() - jobStart, "AC");

        } catch (Exception e) {
            updateResult(submission, "RE", "", "System error: " + e.getMessage());
        } finally {
            if (sandboxId != null) {
                executor.releaseSandbox(sandboxId);
            }
            if (workDir != null) {
                deleteDirectory(workDir.toFile());
            }
        }
    }

    /**
     * Emits one structured JSON line per submission to stdout.
     * Pipe judge-worker output through `grep TIMING` after a load test to aggregate.
     *
     * Example output:
     * TIMING {"submissionId":42,"lang":"cpp","compile_cold_ms":820,"compile_proc_ms":155,
     *          "exec_cold_ms":790,"exec_proc_ms":38,"total_ms":1830,"verdict":"AC"}
     */
    private void logTiming(Long submissionId, String lang, CompileResult cr,
                           long execColdMs, long execProcMs, long totalMs, String verdict) {
        System.out.printf(
            "TIMING {\"submissionId\":%d,\"lang\":\"%s\"," +
            "\"compile_cold_ms\":%d,\"compile_proc_ms\":%d," +
            "\"exec_cold_ms\":%d,\"exec_proc_ms\":%d," +
            "\"total_ms\":%d,\"verdict\":\"%s\"}%n",
            submissionId, lang,
            cr.containerStartMs(), cr.processMs(),
            execColdMs, execProcMs,
            totalMs, verdict
        );
    }

    private void updateResult(Submission sub, String verdict, String stdout, String stderr) {
        sub.setStatus(verdict);
        sub.setStdout(stdout);
        sub.setStderr(stderr);
        repository.save(sub);
    }

    private void deleteDirectory(java.io.File directoryToBeDeleted) {
        java.io.File[] allContents = directoryToBeDeleted.listFiles();
        if (allContents != null) {
            for (java.io.File file : allContents) {
                deleteDirectory(file);
            }
        }
        directoryToBeDeleted.delete();
    }
}
