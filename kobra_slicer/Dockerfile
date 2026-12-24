FROM ubuntu:24.04
SHELL ["/bin/bash", "-o", "pipefail", "-c"]
ARG BUILD_ARCH=aarch64
ARG ORCA_VERSION=2.5.4
ENV DEBIAN_FRONTEND=noninteractive
ENV PYTHONUNBUFFERED=1
WORKDIR /app

RUN apt-get update && apt-get install -y --no-install-recommends \
    python3 python3-pip python3-venv curl ca-certificates git squashfs-tools file \
    libgtk-3-0 libwebkit2gtk-4.1-0 libnotify4 libnss3 libxss1 \
    libxtst6 libatspi2.0-0 libdrm2 libgbm1 libasound2t64 \
    libxkbcommon0 libxcomposite1 libxdamage1 libxrandr2 libopengl0 libgl1 \
    libpango-1.0-0 libcairo2 libglib2.0-0 libfontconfig1 \
    libfreetype6 libdbus-1-3 libsecret-1-0 libcurl4t64 xvfb \
    && rm -rf /var/lib/apt/lists/*

RUN python3 -m venv /opt/venv
COPY requirements.txt /app/requirements.txt
ENV PATH="/opt/venv/bin:$PATH"
RUN pip install --no-cache-dir -r /app/requirements.txt

RUN case "${BUILD_ARCH}" in \
      aarch64) ORCA_FILE="OrcaSlicer_Linux_AppImage_Ubuntu2404_aarch64_V${ORCA_VERSION}.AppImage" ;; \
      amd64) ORCA_FILE="OrcaSlicer_Linux_AppImage_Ubuntu2404_V${ORCA_VERSION}.AppImage" ;; \
      *) echo "Unsupported BUILD_ARCH: ${BUILD_ARCH}"; exit 1 ;; \
    esac && \
    curl -fL "https://github.com/SoftFever/OrcaSlicer/releases/download/v${ORCA_VERSION}/${ORCA_FILE}" -o /tmp/orca.AppImage && \
    file /tmp/orca.AppImage && \
    SQUASHFS_OFFSET=$(python3 -c 'data=open("/tmp/orca.AppImage","rb").read(); print(data.find(b"hsqs"))') && \
    test "${SQUASHFS_OFFSET}" -gt 0 && \
    dd if=/tmp/orca.AppImage of=/tmp/orca.squashfs bs=4M iflag=skip_bytes skip="${SQUASHFS_OFFSET}" status=none && \
    unsquashfs -no-progress -d /opt/orca /tmp/orca.squashfs && \
    rm /tmp/orca.AppImage /tmp/orca.squashfs

# AppImage layouts vary between releases; expose one stable executable path.
RUN set -eux; \
    if [ -x /opt/orca/AppRun ]; then ORCA_ENTRY=/opt/orca/AppRun; \
    else ORCA_ENTRY="$(find -L /opt/orca -type f -perm /111 -iname '*orca*slicer*' -print -quit)"; fi; \
    test -n "$ORCA_ENTRY"; test -x "$ORCA_ENTRY"; \
    ln -s "$ORCA_ENTRY" /usr/local/bin/orca-slicer

# Copy the complete Anycubic profile bundle (machine/process/filament presets and base presets).
RUN git clone --depth 1 --branch "v${ORCA_VERSION}" --filter=blob:none --sparse https://github.com/OrcaSlicer/OrcaSlicer.git /tmp/orca-src && \
    git -C /tmp/orca-src sparse-checkout set resources/profiles/Anycubic && \
    mkdir -p /opt/orca-profiles && \
    cp -a /tmp/orca-src/resources/profiles/Anycubic /opt/orca-profiles/ && \
    curl -fL https://raw.githubusercontent.com/OrcaSlicer/OrcaSlicer/v${ORCA_VERSION}/resources/profiles/Anycubic.json -o /opt/orca-profiles/Anycubic.json && \
    test -s /opt/orca-profiles/Anycubic.json && \
    python3 -c 'import json,pathlib; p=pathlib.Path("/opt/orca-profiles/Anycubic/machine/Anycubic Kobra X 0.4 nozzle.json"); d=json.loads(p.read_text()); assert d.get("enable_long_retraction_when_cut") == "0"; assert d.get("retraction_distances_when_cut") == ["0"]; d["retraction_distances_when_cut"]=["10"]; p.write_text(json.dumps(d,indent=2))' && \
    rm -rf /tmp/orca-src

# Keep the API and updater as separate application files in the runtime image.
COPY server/ /app/
COPY config.yaml /app/addon-config.yaml
COPY run.sh /run.sh
RUN chmod +x /run.sh
EXPOSE 8098
CMD ["/run.sh"]
