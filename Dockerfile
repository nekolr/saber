FROM maven:3.9.16-eclipse-temurin-25 AS build

WORKDIR /usr/src/app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates gnupg \
    && curl -fsSL https://deb.nodesource.com/setup_22.x | bash - \
    && apt-get install -y --no-install-recommends nodejs \
    && rm -rf /var/lib/apt/lists/*

# 先利用 Maven 与 npm 依赖缓存层
COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src/saber-chan/package.json src/saber-chan/package-lock.json src/saber-chan/
RUN cd src/saber-chan && npm ci

COPY . .
RUN cd src/saber-chan && npm run build \
    && cd /usr/src/app && mvn -B clean package -Dskip.frontend=true


FROM eclipse-temurin:25-jre

WORKDIR /app

COPY --from=build /usr/src/app/target/saber.jar /app/saber.jar

VOLUME ["/root/saber"]

EXPOSE 8888

CMD ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/saber.jar"]
