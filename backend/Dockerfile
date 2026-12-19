FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build
COPY pom.xml ./
COPY campus-common/pom.xml campus-common/
COPY campus-domain/pom.xml campus-domain/
COPY campus-api/pom.xml campus-api/
RUN mvn dependency:go-offline -B
COPY campus-common/src campus-common/src
COPY campus-domain/src campus-domain/src
COPY campus-api/src campus-api/src
RUN mvn package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
COPY --from=builder /build/campus-api/target/campus-api-*.jar app.jar
RUN chown -R appuser:appgroup /app
USER appuser
EXPOSE 8080
ENV TZ="Asia/Shanghai"
ENV JAVA_OPTS="-Xms256m -Xmx448m -XX:MaxMetaspaceSize=160m -XX:+UseG1GC -XX:+UseContainerSupport -Duser.timezone=Asia/Shanghai"
HEALTHCHECK --interval=20s --timeout=5s --start-period=40s --retries=5 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health | grep -q UP || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
