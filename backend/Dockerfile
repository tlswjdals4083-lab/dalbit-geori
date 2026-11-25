# 앵콜골목 백엔드 (Render 무료 웹 서비스용). 저장소 루트의 render.yaml이 이 파일로 빌드한다.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --version -q
COPY src ./src
RUN ./gradlew bootJar -q -x test

FROM eclipse-temurin:21-jre
WORKDIR /app
ENV TZ=Asia/Seoul
COPY --from=build /src/build/libs/*.jar /app/app.jar
# 미리 받아 둔 서울시 역 정보·역 시간표(해외 서버에서 서울시 API가 막혀도 막차를 계산할 수 있게)
COPY seed/ /app/data/
# 무료 인스턴스(메모리 512MB, CPU 0.1)에 맞춘 JVM 옵션
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k"
EXPOSE 8080
CMD ["java", "-jar", "/app/app.jar", "--spring.profiles.active=prod"]
