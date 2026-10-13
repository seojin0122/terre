# Terre 백엔드 (Spring Boot). 빌드 단계와 실행 단계를 나눠 이미지를 작게 만든다. (참고 코드와 동일)
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon -q dependencies > /dev/null
COPY src src
RUN ./gradlew --no-daemon -q bootJar -x test

FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 terre && mkdir -p /data/uploads /data/exports && chown -R terre /data
WORKDIR /app
COPY --from=build /src/build/libs/*.jar app.jar
USER terre
ENV UPLOAD_DIR=/data/uploads JAVA_TOOL_OPTIONS="-Dfile.encoding=UTF-8 -XX:MaxRAMPercentage=60"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
