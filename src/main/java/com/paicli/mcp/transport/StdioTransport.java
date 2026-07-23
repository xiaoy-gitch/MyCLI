package com.paicli.mcp.transport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 实现的是一个 MCP（Model Context Protocol）客户端中的 stdio 传输层.
 * StdioTransport 负责通过 标准输入 stdin / 标准输出 stdout 与一个外部 MCP Server 进程通信。
 * Java程序 (paicli)
 *         |
 *         | stdin 写 JSON
 *         ↓
 *   MCP Server进程
 *         |
 *         | stdout 返回 JSON
 *         ↓
 * Java程序接收
 * 浏览器 <---- HTTP ----> Web服务器
 * 客户端 <---- stdin/stdout ----> MCP服务进程
 */
public class StdioTransport implements McpTransport {
//    Java对象 ⇄ JSON
    private static final ObjectMapper MAPPER = new ObjectMapper();
//    保存子进程MCP Server错误日志最多200行,防止内存泄漏使用环形缓存
    private static final int MAX_STDERR_LINES = 200;

    private final Process process;
//    写入子进程stdin，将Java向MCP Server发送消息写入缓存。
    private final BufferedWriter stdin;
//    消息监听器，服务器返回的消息会通知所有监听器
    private final List<Consumer<JsonNode>> listeners = new CopyOnWriteArrayList<>();
//    stderr缓存：保存错误日志。为什么Deque？因为需要：头删除，尾增加
    private final ArrayDeque<String> stderrRing = new ArrayDeque<>();
//    锁：保护：stderrRing，因为：stderr线程写日志，主线程读取日志，必须同步。
    private final Object stderrLock = new Object();
//    当前transport是否关闭，为什么volatile？
    private volatile boolean closed;

    public StdioTransport(String command, List<String> args, Map<String, String> env, Path workingDir) throws IOException {
        //拼接命令
        List<String> commandLine = new ArrayList<>();
        commandLine.add(command);
        if (args != null) {
            commandLine.addAll(args);  //共同构成一个命令
        }
        //相当于执行命令
        ProcessBuilder builder = new ProcessBuilder(commandLine);
        //这是指定的可操作目录
        if (workingDir != null) {
            builder.directory(workingDir.toFile());
        }
        //设置环境变量
        if (env != null && !env.isEmpty()) {
            builder.environment().putAll(env);
        }
        //确认一下有没有正确识别配置：
        System.out.println("MCP command = " + commandLine);
        System.out.println("MCP PATH = " + builder.environment().get("PATH"));
        //启动进程：
        this.process = builder.start();
        //获取stdin写入流
        this.stdin = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        startStdoutReader(); //监听：正常返回消息
        startStderrReader(); //监听：错误日志
    }
    //发送MCP请求：
    @Override
    public synchronized void send(JsonNode message) throws IOException {
        if (closed) {
            throw new IOException("MCP stdio transport already closed");
        }
        //JSON序列化后写入stdin
        stdin.write(MAPPER.writeValueAsString(message));
        stdin.newLine();
        stdin.flush();
    }

    @Override
    public void onReceive(Consumer<JsonNode> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    @Override
    public List<String> stderrLines() {
        synchronized (stderrLock) {
            return List.copyOf(stderrRing);
        }
    }

    @Override
    public Long processId() {
        return process.pid();
    }

    @Override
    public String transportName() {
        return "stdio";
    }

    /**
     * close()
     *  |
     *  |
     * 关闭stdin
     *  |
     *  |
     * 等待1秒
     *  |
     *  |
     * 还没退出
     *  |
     *  |
     * destroy()
     *  |
     *  |
     * 等待2秒
     *  |
     *  |
     * kill -9
     */
    @Override
    public void close() {
        closed = true;
        // 关 stdin 让子进程读到 EOF，给一次优雅退出窗口（1 秒）。
        // shutdown 通知由 McpClient.close 在调本方法之前发出，子进程拿到 EOF 后通常会立即退出。
        try {
            stdin.close();
        } catch (IOException ignored) {
        }
        try {
            if (process.waitFor(1, TimeUnit.SECONDS)) {
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            return;
        }
        // 优雅窗口超时，发 SIGTERM
        process.destroy();
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
        }
    }

    private void startStdoutReader() {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank()) {
                        continue;
                    }
                    JsonNode message = MAPPER.readTree(line);
                    for (Consumer<JsonNode> listener : listeners) {
                        listener.accept(message);
                    }
                }
            } catch (Exception e) {
                appendStderr("[paicli] stdout reader stopped: " + e.getMessage());
            }
        }, "paicli-mcp-stdio-stdout");
        thread.setDaemon(true);
        thread.start();
    }

    private void startStderrReader() {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    appendStderr(line);
                }
            } catch (IOException e) {
                appendStderr("[paicli] stderr reader stopped: " + e.getMessage());
            }
        }, "paicli-mcp-stdio-stderr");
        thread.setDaemon(true);
        thread.start();
    }

    private void appendStderr(String line) {
        synchronized (stderrLock) {
            while (stderrRing.size() >= MAX_STDERR_LINES) {
                stderrRing.removeFirst();
            }
            stderrRing.addLast(line);
        }
    }
}
