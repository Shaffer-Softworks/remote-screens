# The add-on image. Built from addon/ after tools/package_addon.sh has put the server, the editor and the
# player app in addon/dist/ (CI does both; see .github/workflows/addon.yml).
FROM getsentry/sentry-cli:3.8.2 AS sentry-cli

# The bridge that draws for ESP32 panels, with the 3.6 series of Mbed TLS that the panels have too. On the same base as below, so that it finds the C library it was built for.
FROM eclipse-temurin:21-jre-alpine AS esp32-bridge
RUN apk add --no-cache cmake g++ mbedtls3-dev mbedtls3-static samurai
ADD dist/esp32-bridge.tar.gz /source/
RUN cmake -S /source/firmware/esphome-mirror -B /build -G Ninja -DCMAKE_BUILD_TYPE=Release -DMIRROR_TESTS=OFF \
        -DMBEDCRYPTO="/usr/lib/libmbedcrypto.a;/usr/lib/libeverest.a;/usr/lib/libp256m.a" -DCMAKE_EXE_LINKER_FLAGS="-static-libgcc -static-libstdc++" \
    && cmake --build /build --target mirror_bridge \
    && mkdir /esp32 \
    && cp /build/mirror_bridge /source/firmware/esp32/fonts/Roboto-Regular.ttf /esp32/ \
    && strip /esp32/mirror_bridge \
    && cp /source/firmware/esphome-mirror/THIRD_PARTY.md /esp32/ \
    && cp /source/firmware/esp32/third_party/thorvg/LICENSE /esp32/thorvg-LICENSE \
    && cp /source/firmware/esp32/third_party/cJSON/LICENSE /esp32/cJSON-LICENSE

FROM eclipse-temurin:21-jre-alpine
COPY --from=sentry-cli /bin/sentry-cli /usr/local/bin/sentry-cli

# Java2D draws the maps and needs a font.
RUN apk add --no-cache fontconfig ttf-dejavu android-tools

WORKDIR /app
COPY dist/remote-screens-server.jar /app/remote-screens-server.jar
COPY dist/static /app/static
COPY dist/apk /app/apk
COPY --from=esp32-bridge /esp32 /app/esp32

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=40 -XX:+UseSerialGC -Djava.awt.headless=true"
EXPOSE 8099 8100
CMD ["java", "-jar", "/app/remote-screens-server.jar"]

ARG BUILD_ARCH
ARG BUILD_VERSION
LABEL \
    io.hass.name="Remote Screens" \
    io.hass.type="addon" \
    io.hass.arch="${BUILD_ARCH}" \
    io.hass.version="${BUILD_VERSION}" \
    org.opencontainers.image.source="https://github.com/Shaffer-Softworks/remote-screens" \
    org.opencontainers.image.licenses="Apache-2.0"
