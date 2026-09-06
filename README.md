# Arbiter — Distributed Code Execution Engine

A production-grade, asynchronous code judging engine — the same architecture used by LeetCode, Codeforces, and HackerRank. Built from scratch as a multi-module Maven microservice system.

## Architecture

```
+-------------------------------------------------------------+
|                        CLIENT                               |
|          POST /api/execute  ->  GET /api/submissions/{id}   |
+--------------------+----------------------------------------+
                     | HTTP
                     v
+-------------------------------------------------------------+
|                    api-gateway  (:8080)                     |
|  1. Save submission -> PostgreSQL (status: PENDING)         |
|  2. LPUSH submission ID -> Redis queue                      |
|  3. Return HTTP 202 Accepted + submissionId immediately     |
+--------------------+----------------------------------------+
                     | Redis LPUSH/BRPOP
                     v
+-------------------------------------------------------------+
|                  judge-worker  (N instances)                |
|  1. BRPOP from Redis (blocking pop, no spin-wait)           |
|  2. Fetch test cases from PostgreSQL                        |
|  3. Compile + run code in isolated Docker container         |
|  4. Compare output vs expected -> WA / AC / TLE / RE / CE  |
|  5. Update submission status in PostgreSQL                  |
+-------------------------------------------------------------+
                     |
         +-----------+-----------+
         v                       v
  PostgreSQL (:5433)         Redis (:6379)
  (submissions, test_cases)  (submission_queue)
```

## Module Structure

```
Arbiter/                          <- Parent Maven POM
├── common/                       <- Shared domain library
│   └── src/main/java/com/judge/common/
│       ├── entity/               <- JPA entities (Submission, TestCase)
│       └── repository/           <- Spring Data repositories
├── api-gateway/                  <- HTTP ingestion service
│   └── src/main/java/com/judge/
│       └── controller/           <- ExecutionController (Producer)
└── judge-worker/                 <- Background execution service
    └── src/main/java/com/judge/worker/
        ├── executor/             <- Strategy Pattern (CppExecutor, JavaExecutor)
        │   └── sandbox/          <- DockerRunner (ProcessBuilder)
        └── worker/               <- ExecutionWorker (Consumer loop)
```

The `common` module is a shared library JAR depended on by both services. This eliminates entity duplication and schema drift — the primary failure mode of naive microservice splits.

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 4.1.1 |
| Message Queue | Redis 7 (LPUSH / BRPOP) |
| Database | PostgreSQL 15 |
| Migrations | Flyway |
| Sandbox | Docker (per-submission ephemeral containers) |
| Build | Maven (multi-module) |

## Design Decisions

### Why Redis over Kafka/RabbitMQ?
Redis LPUSH/BRPOP gives us exactly-once delivery semantics for a single consumer without the operational overhead of a broker. For a horizontally scaled judge, this is the right tradeoff — each worker independently pops from the same list.

### Why the Strategy Pattern for executors?
LanguageExecutor is an interface with compile() and execute() methods. Adding Python support is zero modification to existing code — just implement the interface and Spring auto-discovers it via @Component. O(1) language additions.

### Why double the JVM heap in Docker memory limits?
The JavaExecutor gives the Docker container 64MB more RAM than the JVM -Xmx. Without this, the Linux OOM killer silently kills the container (Exit Code 137) before the JVM can throw OutOfMemoryError — making the verdict RE instead of MLE. This is a real production edge case.

### Why not copy entities into both services?
Schema drift. If Submission.java is modified in one copy and not the other, you get silent bugs that corrupt verdict data. The common module is a versioned JAR — both services compile against the same class, so mismatches are caught at build time.

### Shared database tradeoff
Both services connect to the same PostgreSQL instance. This is a deliberate simplification — a production deployment would give each service its own datastore. The architecture is designed so this migration is isolated to the common module.

## Running Locally

### Prerequisites
- Java 21+, Maven 3.9+, Docker Desktop

### 1. Start infrastructure
```bash
docker run --name judge-postgres -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=judge -p 5433:5432 -d postgres:15-alpine
docker run --name judge-redis -p 6379:6379 -d redis:7-alpine
```

### 2. Build all modules
```bash
./mvnw clean install -DskipTests
```

### 3. Start the API Gateway (Terminal 1)
```bash
cd api-gateway && ../mvnw spring-boot:run
```

### 4. Start the Judge Worker (Terminal 2)
```bash
cd judge-worker && ../mvnw spring-boot:run
```

### 5. Submit code
```bash
curl -X POST http://localhost:8080/api/execute \
  -H "Content-Type: application/json" \
  -d '{"code":"#include <iostream>\nusing namespace std;\nint main(){int a,b;cin>>a>>b;cout<<a+b<<endl;}","language":"cpp","stdin":"","timeLimitMs":2000,"memoryLimitMb":256}'
```

### 6. Poll for verdict
```bash
curl http://localhost:8080/api/submissions/1
```

## Verdict Types

| Verdict | Meaning |
|---|---|
| AC | Accepted — all test cases passed |
| WA | Wrong Answer — output did not match expected |
| CE | Compile Error — code failed to compile |
| TLE | Time Limit Exceeded — Docker timeout |
| MLE | Memory Limit Exceeded — container OOM killed |
| RE | Runtime Error — non-zero exit code |

## Load Test Results

Tested with 20 concurrent submissions against a single worker instance:

```
Gateway accepted:  20/20 submissions (100% success rate)
Worker completed:  20/20 AC verdicts
Worker throughput: 0.6 submissions/sec (single worker)
```

**Single worker:**
```n
Gateway accepted:  20/20 submissions (100% success rate)
Worker completed:  20/20 AC verdicts
Worker throughput: 0.6 submissions/sec
```n
**Two workers, same host:**
```n
Worker completed:  20/20 AC verdicts
Worker throughput: 0.57 submissions/sec (no improvement)
```n
**Finding:** Adding a second worker on the same machine yielded no throughput gain. Docker cold-start is CPU-bound — two containers spawning simultaneously saturate the local CPU. Each submission takes ~1.7s, dominated by container startup. True horizontal scaling requires separate hosts, which the stateless architecture supports.

