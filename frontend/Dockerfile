FROM node:24.12.0-bookworm-slim@sha256:7326fb2dbdce998edd72140946851be64ef4a643e8715e138ca467e8e9d92c99 AS build
WORKDIR /workspace/frontend
COPY package.json package-lock.json ./
RUN --mount=type=cache,id=voiceguard-frontend-npm,target=/root/.npm,sharing=locked \
    npm ci --omit=dev --prefer-offline --no-audit --no-fund

# These named Compose contexts share the original sample data and historical measurements.
COPY --from=dataset sample-calls.json sample-upload.csv /workspace/data/
COPY --from=reports performance-20261205T162815617467500Z-b13f206e.json \
    accuracy-20261205T162815617467500Z-b13f206e.json \
    hybrid-20261205T163543.205621700Z-4ae4bad2.json /workspace/benchmarks/
COPY index.html tsconfig.json vite.config.ts ./
COPY src/ src/
ENV VITE_API_URL=/api
RUN npm run build

FROM nginx:1.30.0-alpine@sha256:0272e4604ed93c1792f03695a033a6e8546840f86e0de20a884bb17d2c924883
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/frontend/dist/ /usr/share/nginx/html/
