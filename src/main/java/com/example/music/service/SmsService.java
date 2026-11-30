package com.example.music.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 短信验证码发送服务。
 *
 * <p>默认是「模拟模式」：不会真的发短信，只把验证码打印到后端控制台，
 * 同时接口会把验证码回传给前端（响应里的 devCode），方便没有短信通道时演示和测试。</p>
 *
 * <p>要真正发到用户手机上，按这三步改：</p>
 * <ol>
 *     <li>去阿里云/腾讯云开通短信服务，申请通过「签名」和「正文模板」（模板里要有 ${code} 变量）；</li>
 *     <li>把 application.properties 里的 app.sms.mock 改成 false；</li>
 *     <li>把下面 send() 方法体换成 SDK 调用（注释里给了阿里云写法），Controller 一行都不用动。</li>
 * </ol>
 */
@Service
public class SmsService {

    @Value("${app.sms.mock:true}")
    private boolean mock;

    public boolean isMock() {
        return mock;
    }

    /**
     * @param phone 手机号
     * @param code  6 位验证码
     * @param scene login / register
     */
    public void send(String phone, String code, String scene) {
        if (mock) {
            String sceneName = "register".equals(scene) ? "注册" : "登录";
            System.out.println("==================================================");
            System.out.println("[模拟短信] 手机号 : " + phone);
            System.out.println("[模拟短信] 场景   : " + sceneName);
            System.out.println("[模拟短信] 验证码 : " + code + "  （5 分钟内有效）");
            System.out.println("==================================================");
            return;
        }

        /*
         * ---- 真实短信（阿里云示例）----
         * pom.xml 需要加：
         *   <dependency>
         *     <groupId>com.aliyun</groupId>
         *     <artifactId>dysmsapi20170525</artifactId>
         *     <version>3.0.0</version>
         *   </dependency>
         *
         * 代码：
         *   com.aliyun.teaopenapi.models.Config config = new com.aliyun.teaopenapi.models.Config()
         *           .setAccessKeyId(System.getenv("ALIYUN_AK_ID"))
         *           .setAccessKeySecret(System.getenv("ALIYUN_AK_SECRET"));
         *   config.endpoint = "dysmsapi.aliyuncs.com";
         *   com.aliyun.dysmsapi20170525.Client client = new com.aliyun.dysmsapi20170525.Client(config);
         *   com.aliyun.dysmsapi20170525.models.SendSmsRequest req =
         *           new com.aliyun.dysmsapi20170525.models.SendSmsRequest()
         *                   .setPhoneNumbers(phone)
         *                   .setSignName("你的短信签名")
         *                   .setTemplateCode("SMS_123456789")
         *                   .setTemplateParam("{\"code\":\"" + code + "\"}");
         *   client.sendSms(req);
         */
        throw new IllegalStateException("真实短信通道还没配置：app.sms.mock=false，但 SmsService.send() 里还没写 SDK 调用");
    }
}
