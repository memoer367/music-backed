package com.example.music.config;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一异常出口。
 *
 * <p>改造前：有的接口返回 {code,msg}，有的返回 {code,msg,data}，
 * 出错时又变成 Spring 默认的 {timestamp,status,error,path}，前端要写两套判断。
 * 现在全部统一成 {code, msg, data}，并且不再把数据库原始报错/SQL 语句回显给浏览器
 * （原来 application.properties 里 include-message=always，等于把异常详情送给攻击者）。</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static ResponseEntity<Map<String, Object>> body(HttpStatus status, String msg) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", status.value());
        result.put("msg", msg);
        result.put("data", null);
        return ResponseEntity.status(status).body(result);
    }

    /** 代码里主动抛的业务异常（401/400/404 等） */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> onResponseStatus(ResponseStatusException e) {
        HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String msg = e.getReason() == null ? status.getReasonPhrase() : e.getReason();
        return body(status, msg);
    }

    /** 参数缺失 / 类型不对 / JSON 写错 —— 都是客户端的锅，算 400 */
    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class
    })
    public ResponseEntity<Map<String, Object>> onBadRequest(Exception e) {
        return body(HttpStatus.BAD_REQUEST, "请求参数不正确");
    }

    /** 上传超过大小限制 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> onTooLarge(MaxUploadSizeExceededException e) {
        return body(HttpStatus.PAYLOAD_TOO_LARGE, "文件太大，单个文件最大 200MB、一次最多 600MB");
    }

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<Map<String, Object>> onNotFound(NoHandlerFoundException e) {
        return body(HttpStatus.NOT_FOUND, "接口不存在");
    }

    /** 数据库错误：日志里留详情，只给前端一句人话 */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>> onDatabase(DataAccessException e) {
        System.err.println("[数据库错误] " + e.getMessage());
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "数据库操作失败，请稍后重试");
    }

    /** 兜底：任何没预料到的异常都不把堆栈/内部信息漏给前端 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> onAny(Exception e) {
        System.err.println("[未处理异常] " + e.getClass().getName() + ": " + e.getMessage());
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误，请稍后重试");
    }
}
