ARG BUILD_FROM=ubuntu:24.04
FROM ${BUILD_FROM}
ENV DEBIAN_FRONTEND=noninteractive
ENV PYTHONUNBUFFERED=1
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends \
 python3 python3-pip python3-venv curl ca-certificates \
 libgtk-3-0 libwebkit2gtk-4.1-0 libnotify4 libnss3 libxss1 \
 libxtst6 libatspi2.0-0 libdrm2 libgbm1 libasound2t64 \
 libxkbcommon0 libxcomposite1 libxdamage1 libxrandr2 \
 libpango-1.0-0 libcairo2 libglib2.0-0 libfontconfig1 \
 libfreetype6 libdbus-1-3 libsecret-1-0 libcurl4t64 \
 && rm -rf /var/lib/apt/lists/*
RUN python3 -m venv /opt/venv
ENV PATH="/opt/venv/bin:$PATH"
RUN pip install --no-cache-dir fastapi uvicorn python-multipart
ARG ORCA_VERSION=2.5.4
ARG ORCA_ARCH=aarch64
RUN if [ "$ORCA_ARCH" = "aarch64" ]; then \
 ORCA_FILE="OrcaSlicer_Linux_AppImage_Ubuntu2404_aarch64_V${ORCA_VERSION}.AppImage"; \
 else ORCA_FILE="OrcaSlicer_Linux_AppImage_Ubuntu2404_V${ORCA_VERSION}.AppImage"; fi && \
 curl -fL "https://github.com/SoftFever/OrcaSlicer/releases/download/v${ORCA_VERSION}/${ORCA_FILE}" -o /tmp/orca.AppImage && \
 chmod +x /tmp/orca.AppImage && cd /opt && /tmp/orca.AppImage --appimage-extract && \
 mv squashfs-root orca && rm /tmp/orca.AppImage
COPY server/ /app/
COPY run.sh /run.sh
RUN chmod +x /run.sh
EXPOSE 8098
CMD ["/run.sh"]
