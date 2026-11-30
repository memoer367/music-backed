package com.example.music.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 1) 把项目目录下的 uploads/ 暴露成 /uploads/** 静态资源，
 *    这样导入的音频可以直接用 <audio src="/uploads/u123_1.mp3"> 播放。
 * 2) 注册登录拦截器：/api/** 全部需要 token，只有注册/登录/发验证码这几个除外。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** 不需要登录就能访问的接口（注册、登录、发验证码） */
    private static final String[] PUBLIC_API = {
            "/api/auth/login",
            "/api/auth/register",
            "/api/auth/phone-login",
            "/api/auth/phone-register",
            "/api/auth/send-code"
    };

    private final Path uploadDir;
    private final AuthInterceptor authInterceptor;

    public WebConfig(@Value("${app.upload.dir:uploads}") String dir,
                     AuthInterceptor authInterceptor) {
        this.uploadDir = Paths.get(dir).toAbsolutePath().normalize();
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = uploadDir.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/uploads/**").addResourceLocations(location);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 只拦 /api/**；/uploads/**、/music/**、/js/**、index.html 这些静态资源不拦，
        // 否则 <audio> 播放、<a> 下载会因为带不了请求头而失败。
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(PUBLIC_API);
    }
}
