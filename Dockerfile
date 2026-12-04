# syntax=docker/dockerfile:1
# Production image: build with Maven, then run on a JDK (javax.tools.JavaCompiler needs a JDK, not a JRE)
# with GnuCOBOL 3.x from apt. Usage: docker build -t seance . && docker run -p 8080:8080 seance

FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
COPY seance-runtime/pom.xml seance-runtime/
COPY seance-core/pom.xml seance-core/
COPY seance-web/pom.xml seance-web/
COPY seance-runtime/src seance-runtime/src
COPY seance-core/src seance-core/src
COPY seance-web/src seance-web/src
COPY samples samples
# -DskipTests still compiles the test classes, so the seance-core test-jar exists for the reactor.
# Skipping test compilation as well would leave no test-jar and break the seance-web build.
RUN --mount=type=cache,target=/root/.m2 mvn -q -B -DskipTests package \
 && cp seance-runtime/target/seance-runtime-*.jar /src/seance-runtime.jar \
 && cp seance-web/target/seance-web.jar /src/seance-web.jar

FROM eclipse-temurin:21-jdk
# gnucobol3 is GnuCOBOL 3.2.0 on this base image (never the 4.0 snapshot package); curl for the HEALTHCHECK;
# tini as PID 1 so that orphaned grandchildren of killed runs are reaped instead of piling up as zombies.
RUN apt-get update \
 && apt-get install -y --no-install-recommends gnucobol3 curl tini \
 && rm -rf /var/lib/apt/lists/* \
 && cobc --version | head -n1 | grep -E 'cobc \(GnuCOBOL\) 3\.' \
 && useradd --system --uid 10001 --home-dir /tmp --shell /usr/sbin/nologin seance
COPY --from=build /src/seance-runtime.jar /opt/seance/seance-runtime.jar
COPY --from=build /src/seance-web.jar /opt/seance/seance-web.jar
ENV SEANCE_RUNTIME_JAR=/opt/seance/seance-runtime.jar \
    SEANCE_WORK_DIR=/tmp/seance \
    HOME=/tmp
USER seance
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
  CMD curl -fsS "http://127.0.0.1:${PORT:-8080}/api/health" > /dev/null || exit 1
# sh -c expands only operator-set variables. exec replaces the shell with the JVM, which runs under tini.
ENTRYPOINT ["/usr/bin/tini", "--", "sh", "-c", "mkdir -p \"$SEANCE_WORK_DIR\" && exec java -XX:MaxRAMPercentage=60 -XX:-UsePerfData -Djava.io.tmpdir=\"$SEANCE_WORK_DIR\" -jar /opt/seance/seance-web.jar"]
