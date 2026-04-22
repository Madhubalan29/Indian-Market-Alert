# ── Stage 1: Build ───────────────────────────────────────────────────────────
FROM node:20-alpine AS builder

WORKDIR /app

# Copy package files first — Docker layer cache for node_modules
# Only re-runs npm install if package.json or package-lock.json changes
COPY package.json ./

RUN npm install --silent

# Copy source code and build
COPY . .

# VITE_API_URL is injected at build time via docker-compose environment
# In production this will be your backend's public URL or ALB DNS
ARG VITE_API_URL=http://localhost:8080
ENV VITE_API_URL=$VITE_API_URL

RUN npm run build

# ── Stage 2: Serve with Nginx ─────────────────────────────────────────────────
FROM nginx:1.25-alpine

# Remove default nginx static assets
RUN rm -rf /usr/share/nginx/html/*

# Copy built React app from builder stage
COPY --from=builder /app/dist /usr/share/nginx/html

# Copy custom nginx config
# This handles React Router (SPA fallback to index.html)
# and proxies /api/* to the backend
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80

# Nginx runs as root by default in the official image — fine for containers
# because the worker processes drop to 'nginx' user automatically
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD wget -qO- http://localhost:80/ || exit 1

CMD ["nginx", "-g", "daemon off;"]