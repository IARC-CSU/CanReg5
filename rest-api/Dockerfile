FROM eclipse-temurin:25-jre-alpine

# Create a non-root user for running the API server
RUN addgroup -S canreg && adduser -S canreg -G canreg

WORKDIR /app

# Create mount points for external configuration and bulk import storage
RUN mkdir -p /config /data/upload /data/report \
    && chown -R canreg:canreg /app /config /data \
    && chmod 700 /data /data/upload /data/report

ARG JAR_FILE=target/canreg-api-*.jar
COPY ${JAR_FILE} /app/canreg-api.jar
RUN chown canreg:canreg /app/canreg-api.jar

USER canreg

EXPOSE 8080

VOLUME ["/config", "/data"]

ENV JAVA_OPTS="-Xms256m -Xmx1024m" \
    SPRING_CONFIG_ADDITIONAL_LOCATION="optional:file:/config/"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/canreg-api.jar"]
