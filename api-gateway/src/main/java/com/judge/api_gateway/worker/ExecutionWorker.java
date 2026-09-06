package com.judge.api_gateway.worker;

import com.judge.api_gateway.entity.Submission;
import com.judge.api_gateway.entity.TestCase;
import com.judge.api_gateway.executor.LanguageExecutor;
import com.judge.api_gateway.model.CompileResult;
import com.judge.api_gateway.model.ExecutionResult;
import com.judge.api_gateway.repository.SubmissionRepository;
import com.judge.api_gateway.repository.TestCaseRepository;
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
        try {
            String runId = UUID.randomUUID().toString();
            workDir = Files.createTempDirectory("submission-" + runId);

            String filename = submission.getLanguage().equals("cpp") ? "solution.cpp" : "Solution.java";
            Path sourceFile = workDir.resolve(filename);
            Files.writeString(sourceFile, submission.getSourceCode());

            CompileResult compileResult = executor.compile(sourceFile, workDir);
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

            int totalTimeMs = 0;
            int maxMemoryMb = 0;

            for (TestCase tc : testCases) {
                ExecutionResult result = executor.execute(workDir, tc.getInputData(), 2000, 256);

                totalTimeMs += result.executionTimeMs();

                if (!result.verdict().equals("AC")) {
                    updateResult(submission, result.verdict(), result.stdout(), result.stderr());
                    return;
                }

                String actualOutput = result.stdout().trim();
                String expectedOutput = tc.getExpectedOutput().trim();

                if (!actualOutput.equals(expectedOutput)) {
                    String waMessage = "Expected: " + expectedOutput + "\nGot: " + actualOutput;
                    updateResult(submission, "WA", result.stdout(), waMessage);
                    return;
                }
            }

            updateResult(submission, "AC", "Passed all " + testCases.size() + " test cases!", "");

        } catch (Exception e) {
            updateResult(submission, "RE", "", "System error: " + e.getMessage());
        } finally {
            if (workDir != null) {
                deleteDirectory(workDir.toFile());
            }
        }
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