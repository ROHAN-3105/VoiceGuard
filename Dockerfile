FROM maven:3.9.11-eclipse-temurin-21@sha256:6fdc855a6ed81d288ca7ca37ac6ff5e9308b612485c0801d70b25a858c83d237 AS toolchain

FROM toolchain AS build
WORKDIR /workspace
COPY pom.xml ./
COPY src/ src/
# One Maven invocation resolves the packaging dependencies. Keep them across source-layer changes.
# Automated tests run separately. The evaluator verifies real audits at runtime.
RUN --mount=type=cache,id=voiceguard-maven-3.9.11,target=/root/.m2/repository,sharing=locked \
    mvn -B -ntp -C -Dmaven.test.skip=true package

FROM toolchain AS evaluator-java
# Keep the Java SE modules and common runtime providers for dynamic loading by Spring and Java.
RUN jlink --add-modules java.se,jdk.charsets,jdk.crypto.ec,jdk.crypto.cryptoki,jdk.localedata,jdk.management,jdk.unsupported,jdk.zipfs \
    --strip-java-debug-attributes --no-header-files --no-man-pages --compress=zip-6 \
    --output /opt/voiceguard-java

FROM ubuntu:22.04@sha256:b000e69a50ff940390233025e7a337fb8469b509e2334fa4d018ac30f3e18cdb AS evaluator
WORKDIR /app
COPY --from=evaluator-java /opt/voiceguard-java /opt/voiceguard-java
ENV JAVA_HOME=/opt/voiceguard-java \
    PATH=/opt/voiceguard-java/bin:$PATH \
    LANG=C.UTF-8 \
    VOICEGUARD_REPORTS_DIRECTORY=/app/reports \
    VOICEGUARD_SEMANTIC_ENABLED=false \
    VOICEGUARD_DATA_DIRECTORY=/app/data
RUN java --version && install -d -m 0755 -o 65532 -g 65532 /app/reports
COPY --from=build /workspace/target/voiceguard-0.1.0.jar app.jar
COPY data/ /app/data/
USER 65532:65532
ENTRYPOINT ["java", "-Xmx512m", "-jar", "/app/app.jar", "--voiceguard.evaluate=true"]

FROM eclipse-temurin:21.0.9_10-jre-jammy@sha256:cc11c035bb25cc709d7b1e3f43cbff15d69e06e2dba23eec431b64627d27e705 AS backend
WORKDIR /app
RUN install -d -m 0755 -o 65532 -g 65532 /app/reports
COPY --from=build /workspace/target/voiceguard-0.1.0.jar app.jar
ENV VOICEGUARD_REPORTS_DIRECTORY=/app/reports \
    VOICEGUARD_SEMANTIC_ENABLED=false
USER 65532:65532
COPY --chown=65532:65532 benchmarks/*.json /app/reports/
ENV SERVER_ADDRESS=0.0.0.0
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
