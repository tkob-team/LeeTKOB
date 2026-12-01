# Checker image. The first argument picks the process (see docker-entrypoint.sh):
#   docker run leetkob-checker --data /data --out /out/predictions.jsonl   (checker command)
#   docker run leetkob-checker worker                                      (check_jobs worker)
# Dependencies are installed at build time, so the checker command runs with --network none.
# The checker command keeps GEMINI_API_KEY (held-out run: --env-file marking.env, model reached
# only through HTTPS_PROXY); with MODEL_OFF=1 the entrypoint removes the key.
FROM ghcr.io/astral-sh/uv:0.13.7 AS uv

FROM python:3.12-slim-bookworm
COPY --from=uv /uv /usr/local/bin/uv

ENV UV_COMPILE_BYTECODE=1 \
    UV_LINK_MODE=copy \
    UV_PYTHON_DOWNLOADS=never \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app
COPY pyproject.toml uv.lock ./
RUN uv sync --locked --no-dev --no-install-project
COPY src ./src
COPY docker-entrypoint.sh /usr/local/bin/docker-entrypoint.sh
RUN uv sync --locked --no-dev \
    && chmod 0755 /usr/local/bin/docker-entrypoint.sh \
    && useradd --create-home --uid 10001 checker

USER checker
ENTRYPOINT ["/usr/local/bin/docker-entrypoint.sh"]
