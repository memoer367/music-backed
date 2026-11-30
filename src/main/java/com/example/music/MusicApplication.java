package com.example.music;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.net.ServerSocket;

@SpringBootApplication
@EnableScheduling // 定时校准统计数字（StatService），不开启的话 @Scheduled 不会跑
public class MusicApplication {

    /** 默认端口，和 application.properties 里的 server.port 保持一致 */
    private static final int DEFAULT_PORT = 8080;
    /** 8080 被占用时往后找，最多试到 8090 */
    private static final int MAX_PORT = 8090;

    public static void main(String[] args) {
        // 启动前先看一眼 8080 有没有人占着。
        // 被占用（多半是上一次启动的实例还活着）就自动换一个空端口，而不是直接抛
        // "Port 8080 was already in use" 让整个应用起不来。
        int port = pickPort(args);
        if (port != DEFAULT_PORT) {
            System.setProperty("server.port", String.valueOf(port));
            System.out.println("================================================================");
            System.out.println(" 8080 已被占用（大概率是之前启动的实例还在跑），本次自动改用 " + port + " 端口。");
            System.out.println(" 访问地址：http://localhost:" + port + "/");
            System.out.println(" 如果想继续用 8080：先结束占用它的进程（项目根目录的双击 free-8080.cmd），再重启。");
            System.out.println("================================================================");
        } else {
            System.setProperty("server.port", String.valueOf(DEFAULT_PORT));
        }
        SpringApplication.run(MusicApplication.class, args);
    }

    /**
     * 决定本次用哪个端口。
     *
     * <p>优先级：命令行/环境里显式指定的 server.port &gt; 8080（空闲时）&gt; 8080 之后第一个空闲端口。</p>
     */
    private static int pickPort(String[] args) {
        // 1) 用户明确指定了端口（--server.port=8081 或 -Dserver.port=8081），听用户的
        int explicit = explicitPort(args);
        if (explicit > 0) {
            return explicit;
        }
        // 2) 默认 8080 空闲就直接用
        if (isFree(DEFAULT_PORT)) {
            return DEFAULT_PORT;
        }
        // 3) 往后找一个空闲的（隧道/局域网通知里会打印实际端口）
        for (int p = DEFAULT_PORT + 1; p <= MAX_PORT; p++) {
            if (isFree(p)) {
                return p;
            }
        }
        return DEFAULT_PORT; // 都被占了就交给 Spring 去报错，至少错误信息是真的
    }

    private static int explicitPort(String[] args) {
        String value = null;
        String fromProperty = System.getProperty("server.port");
        if (fromProperty != null && !fromProperty.isBlank()) {
            value = fromProperty.trim();
        } else if (args != null) {
            for (String a : args) {
                if (a.startsWith("--server.port=")) {
                    value = a.substring("--server.port=".length()).trim();
                    break;
                }
            }
        }
        if (value == null) {
            return -1;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean isFree(int port) {
        try (ServerSocket socket = new ServerSocket(port)) {
            socket.setReuseAddress(true);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
