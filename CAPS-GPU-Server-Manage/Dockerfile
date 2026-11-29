# 백엔드 이미지. 저장소의 CAPS-GPU-Server-Manage 폴더에서 빌드한다.
#   docker build -t caps-gpu/backend:<버전> CAPS-GPU-Server-Manage
# 1단계에서 Gradle로 실행 가능한 jar를 만들고, 2단계는 JRE와 jar만 담는다. 이미지에는 비밀 값을 넣지 않는다(실행할 때 환경 변수로 받는다).
FROM eclipse-temurin:17.0.20.1_1-jdk-noble AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# 의존성만 먼저 받아 두면 소스만 바뀐 빌드에서 이 단계를 다시 쓴다
RUN sh ./gradlew --no-daemon -q dependencies > /dev/null
COPY src src
RUN sh ./gradlew --no-daemon -q bootJar -x test && cp build/libs/*-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:17.0.20.1_1-jre-noble
RUN useradd --system --uid 10001 --no-create-home app
COPY --from=build /app.jar /app/app.jar
USER app
EXPOSE 8080
# 메모리가 2GB인 EC2에서 DB, Redis와 함께 돈다. 힙 상한은 JAVA_OPTS로 바꿀 수 있다
ENV JAVA_OPTS="-Xms128m -Xmx448m -XX:MaxMetaspaceSize=192m -XX:+ExitOnOutOfMemoryError" \
    SPRING_PROFILES_ACTIVE=prod
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
