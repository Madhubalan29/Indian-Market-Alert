# ── Stage 1: Build wheels ────────────────────────────────────────────────────
# Full python:3.11 image has gcc built-in — no apt-get needed for compilation
FROM python:3.11 AS builder

WORKDIR /build

COPY requirements.txt .

# Compile all C extensions and save as wheels
# This layer is cached — only re-runs if requirements.txt changes
RUN pip wheel --no-cache-dir --wheel-dir /wheels -r requirements.txt

# ── Stage 2: Runtime ──────────────────────────────────────────────────────────
# Slim image — no compiler toolchain, just pre-built wheels installed
FROM python:3.11-slim

WORKDIR /app

# Only runtime lib needed: libpq5 (for psycopg2) — much lighter than libpq-dev
RUN apt-get update \
    && apt-get install -y --no-install-recommends libpq5 curl \
    && rm -rf /var/lib/apt/lists/*

# Install from pre-built wheels — zero compilation, fast
COPY --from=builder /wheels /wheels
COPY requirements.txt .
RUN pip install --no-cache-dir --no-index --find-links=/wheels -r requirements.txt

# Copy source code
COPY . .

# Health check
HEALTHCHECK --interval=30s --timeout=10s --start-period=30s --retries=3 \
    CMD python -c "import yfinance, kafka, apscheduler; print('ok')" || exit 1

CMD ["python", "-u", "poller.py"]