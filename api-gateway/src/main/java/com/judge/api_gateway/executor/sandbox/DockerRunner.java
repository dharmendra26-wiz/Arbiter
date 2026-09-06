package com.judge.api_gateway.executor.sandbox;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.List;

public class DockerRunner {
    public record RunResult(int exitCode, String stdout, String stderr, long elapsedMs){}
    public static RunResult run(List<String> dockerArgs, Path workDir) throws IOException, InterruptedException {
        ProcessBuilder pb=new ProcessBuilder();
        pb.command(dockerArgs);
        pb.directory(workDir.toFile());
        long start=System.currentTimeMillis();
        Process process= pb.start();
        String stdout=readStream(process.getInputStream());
        String stderr=readStream(process.getErrorStream());
        int exitCode=process.waitFor();
        long elapsedMs=System.currentTimeMillis()-start;
        return new RunResult(exitCode,stdout,stderr,elapsedMs);
    }
    private static String readStream(InputStream stream) throws IOException{
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(stream))){
            StringBuilder sb=new StringBuilder();
            String line;
            while ((line=reader.readLine())!=null){
                sb.append(line).append("\n");
            }
            return sb.toString();
        }
    }
}
