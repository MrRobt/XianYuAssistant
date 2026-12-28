# ===== 多阶段构建 =====

# 阶段1: 构建前端
FROM node:20-alpine AS frontend-build

WORKDIR /app/vue-code

# 设置 npm 镜像源
RUN npm config set registry https://registry.npmmirror.com

# 先复制依赖文件，利用缓存
COPY vue-code/package.json vue-code/package-lock.json ./
RUN npm ci

# 复制前端源码并构建
COPY vue-code/ ./
RUN npm run build:spring

# 阶段2: 构建后端 JAR
FROM eclipse-temurin:21-jdk-alpine AS backend-build

WORKDIR /app

# 配置阿里云 Maven 镜像
RUN mkdir -p /root/.m2 && echo '<?xml version="1.0" encoding="UTF-8"?><settings xmlns="http://maven.apache.org/SETTINGS/1.2.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.2.0 https://maven.apache.org/xsd/settings-1.2.0.xsd"><mirrors><mirror><id>aliyun</id><mirrorOf>central</mirrorOf><name>Aliyun Maven</name><url>https://maven.aliyun.com/repository/public</url></mirror></mirrors></settings>' > /root/.m2/settings.xml

# 先复制 Maven 配置和 pom.xml，利用缓存
COPY .mvn/ .mvn/
COPY mvnw mvnw.cmd pom.xml ./
RUN chmod +x mvnw

# 复制前端构建产物到 static 目录
COPY --from=frontend-build /app/vue-code/../src/main/resources/static src/main/resources/static/

# 复制后端源码
COPY src/ src/

# 构建 JAR（跳过测试）
RUN ./mvnw clean package -DskipTests

# 阶段3: 运行时镜像
FROM eclipse-temurin:21-jre-alpine

LABEL maintainer="IAMLZY"
LABEL description="XianYuAssistant - 闲鱼自动化管理系统"

WORKDIR /app

# 创建数据目录
RUN mkdir -p /app/dbdata /app/logs /app/ms-playwright

# 安装 Node.js + npm（保留作为后续安装/调试用；当前 Claude 渠道由 Java HttpClient 实现，
# 不再依赖 Claude Code CLI 及其 Bun runtime —— Bun 在 WSL2+Docker Desktop 9p/virtiofs
# 上会 SIGBUS，无法运行）
RUN apk add --no-cache nodejs npm git \
    && npm config set registry https://registry.npmmirror.com \
    && adduser -D -h /home/xia -s /bin/sh xia \
    && mkdir -p /home/xia/.claude /home/xia/.claude/skills \
    && chown -R xia:xia /home/xia

# 从构建阶段复制 JAR
COPY --from=backend-build /app/target/XianYuAssistant-2.0.3.jar app.jar

# 数据持久化卷声明
# 重要：DB / Claude CLI 配置 / 日志 / Playwright 浏览器 都声明为 VOLUME，
# 这样 docker run 忘挂 -v 时 Docker 也会自动生成匿名卷保留数据；
# docker run -v <host>:<volume> 时则把数据写到主机，永不丢失。
VOLUME ["/app/dbdata", "/app/logs", "/app/ms-playwright", "/home/xia/.claude"]

# 暴露端口
EXPOSE 12400

# 环境变量（Claude 代理三件套，由宿主通过 -e 注入；与 Claude Code CLI 协议相同）
ENV JAVA_OPTS="-Xms256m -Xmx512m"
ENV SERVER_PORT=12400
ENV ALI_API_KEY=""
ENV ANTHROPIC_AUTH_TOKEN=""
ENV ANTHROPIC_BASE_URL=""
ENV ANTHROPIC_DEFAULT_SONNET_MODEL="claude-sonnet-5"
ENV ANTHROPIC_DEFAULT_HAIKU_MODEL="claude-haiku-4-5"
ENV ANTHROPIC_DEFAULT_OPUS_MODEL="claude-opus-5"

# 启动命令
ENTRYPOINT ["sh", "-c", "java ${JAVA_OPTS} -Dserver.port=${SERVER_PORT} -jar app.jar"]
