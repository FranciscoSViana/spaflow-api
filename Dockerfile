# syntax=docker/dockerfile:1

FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

COPY build.gradle settings.gradle ./
COPY gradle/ gradle/
COPY src/main/ src/main/

RUN java -classpath gradle/wrapper/gradle-wrapper.jar \
        org.gradle.wrapper.GradleWrapperMain --no-daemon --console=plain bootJar \
    && mkdir -p /out \
    && set -- $(find build/libs -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar') \
    && test "$#" -eq 1 \
    && cp "$1" /out/spaflow-api.jar

FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

RUN groupadd --gid 10001 spaflow \
    && useradd --uid 10001 --gid 10001 --no-create-home \
       --home-dir /app --shell /usr/sbin/nologin spaflow

COPY --from=build --chown=10001:10001 /out/spaflow-api.jar /app/spaflow-api.jar

ENV SPRING_PROFILES_ACTIVE=prod \
    PORT=8080 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65.0 -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8"

EXPOSE 8080
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/spaflow-api.jar"]
