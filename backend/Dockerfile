# ── Stage 1: Build ──────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-21 AS builder

WORKDIR /build

# Cache dependency layer — only re-runs when pom.xml changes
COPY pom.xml .
RUN mvn dependency:go-offline -B -q

# Build the fat JAR
COPY src ./src
RUN mvn package -DskipTests -B -q

# Extract layered JAR for optimized Docker image
RUN java -Djarmode=layertools -jar target/aws-infrastructure-monitor-*.jar extract

# ── Stage 2: Runtime ────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-jammy AS runtime

# Security: run as non-root
RUN addgroup --system appgroup && adduser --system appuser --ingroup appgroup
USER appuser

WORKDIR /app

# Copy layered JAR in optimal cache order
COPY --from=builder /build/dependencies/ ./
COPY --from=builder /build/spring-boot-loader/ ./
COPY --from=builder /build/snapshot-dependencies/ ./
COPY --from=builder /build/application/ ./

# JVM tuning for containers (Java 21):
# -XX:+UseZGC         — low-pause GC suitable for monitoring app with spiky loads
# -XX:MaxRAMPercentage — honour the container memory limit (cgroups)
# -XX:+EnableDynamicAgentLoading — needed for some Spring Boot actuator features
# --enable-preview    — allow preview features (records, pattern matching refinements)
ENV JAVA_OPTS="\
  -XX:+UseZGC \
  -XX:MaxRAMPercentage=75.0 \
  -XX:+EnableDynamicAgentLoading \
  -Djava.security.egd=file:/dev/./urandom \
  -Dspring.backgroundpreinitializer.ignore=true"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=10s --start-period=40s --retries=3 \
  CMD curl -f http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]
