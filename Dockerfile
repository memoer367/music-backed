# ============================================================
# 云端运行用的容器配置（Render / Zeabur / 任何支持 Docker 的平台都能用）
#
# 分两阶段：先在构建阶段用 Maven 打出 jar，运行阶段只留 JRE，
# 这样最终镜像比较小（约 200MB，主要是 3 首内置 mp3 + JRE）。
# ============================================================

# ---------- 阶段 1：编译 ----------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# 先只拷 pom.xml 并预下载依赖，改代码时这一层能复用缓存。
# 末尾 || true：预下载只是个优化，万一某个可选依赖拉不到，也不要因此让整个构建失败。
COPY pom.xml .
RUN mvn -B -q dependency:go-offline || true

# 再拷源码编译打包（跳过测试）
COPY src ./src
RUN mvn -B -q package -DskipTests

# ---------- 阶段 2：运行 ----------
FROM eclipse-temurin:17-jre
WORKDIR /app

COPY --from=build /build/target/*.jar app.jar

# 时区设为北京时间，数据库里 NOW() 之类的时间才不会差 8 小时
ENV TZ=Asia/Shanghai
# 免费云主机内存小（如 Render 免费版 512MB），让 JVM 按容器内存自适应
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Dfile.encoding=UTF-8"

EXPOSE 8080
# 云端平台会用环境变量 PORT 指定端口，没有就用 8080
CMD ["sh", "-c", "java -jar app.jar --server.port=${PORT:-8080}"]
