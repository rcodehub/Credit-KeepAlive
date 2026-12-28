# The build passes in the newest ntfy release (.github/scripts/ntfy_version.sh). This one is used for a build by hand.
ARG NTFY_VERSION=v2.39.0
FROM binwiederhier/ntfy:${NTFY_VERSION} AS ntfy

FROM python:3.12-slim

# Set by the build (see .github/workflows/docker.yml). Shown in the dashboard footer.
ARG APP_VERSION=dev
ENV APP_VERSION=${APP_VERSION} \
    PYTHONUNBUFFERED=1 \
    DB_PATH=/data/cards.db \
    TZ=America/New_York \
    NTFY_LISTEN_HTTP=:2586 \
    NTFY_CACHE_FILE=/data/ntfy/cache.db \
    NTFY_AUTH_FILE=/data/ntfy/auth.db \
    NTFY_AUTH_DEFAULT_ACCESS=deny-all \
    NTFY_ENABLE_LOGIN=true

# The ntfy server runs in this same container. Its program is copied from the official image.
COPY --from=ntfy /usr/bin/ntfy /usr/local/bin/ntfy

RUN apt-get update \
    && apt-get install -y --no-install-recommends tzdata \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY requirements.txt .
# pip installs the packages above, then is removed so its own code isn't left in the image.
RUN pip install --no-cache-dir -r requirements.txt \
    && pip uninstall -y pip

COPY app.py webpush.py app-icon.png ntfy_accounts.py gunicorn.conf.py entrypoint.sh ./
# The Android app, which phones update from this server.
COPY android-app ./android-app
# Files saved on Windows can carry CRLF line endings, which break the shell script.
RUN sed -i 's/\r$//' entrypoint.sh && chmod +x entrypoint.sh

VOLUME /data
EXPOSE 8080 2586

CMD ["./entrypoint.sh"]
