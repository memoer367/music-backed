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
        // 启动前先确定端口。优先级：命令行/系统属性 > 环境变量 PORT（云平台用它指定端口）
        // > 8080（空闲时）> 8080 之后第一个空闲端口。
        // 之所以自己算：8080 被上一次没退干净的实例占着时，直接抛
        // "Port 8080 was already in use" 会让整个应用起不来，换成空闲端口更友好。
        int port = pickPort(args);
        System.setProperty("server.port", String.valueOf(port));
        if (port != DEFAULT_PORT) {
            System.out.println("================================================================");
            System.out.println(" 本次使用端口 " + port + "（8080 被占用，或由 PORT 环境变量指定）。");
            System.out.println(" 本机访问地址：http://localhost:" + port + "/");
            System.out.println(" 想继续用 8080：先结束占用它的进程（项目根目录双击 free-8080.cmd），再重启。");
            System.out.println("================================================================");
        }
        SpringApplication.run(MusicApplication.class, args);
    }

    /** 决定本次用哪个端口。 */
    private static int pickPort(String[] args) {
        // 1) 命令行 / 系统属性里明确指定了端口（--server.port=8081 或 -Dserver.port=8081）
        int explicit = explicitPort(args);
        if (explicit > 0) {
            return explicit;
        }
        // 2) 云平台（Render 等）通过环境变量 PORT 指定端口，必须优先听它的
        int fromEnv = envPort();
        if (fromEnv > 0) {
            return fromEnv;
        }
        // 3) 默认 8080 空闲就直接用
        if (isFree(DEFAULT_PORT)) {
            return DEFAULT_PORT;
        }
        // 4) 往后找一个空闲的
        for (int p = DEFAULT_PORT + 1; p <= MAX_PORT; p++) {
            if (isFree(p)) {
                return p;
            }
        }
        return DEFAULT_PORT; // 都被占了就交给 Spring 去报错，至少错误信息是真的
    }

    private static int envPort() {
        String value = System.getenv("PORT");
        if (value == null || value.isBlank()) {
            return -1;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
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
