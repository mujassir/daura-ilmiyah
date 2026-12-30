# The quiz service on this computer, as `npm run dev` runs it: for trying things out, never for real quizzes. The live one is on Cloudflare.
# Debian, not Alpine: Cloudflare's local runtime needs glibc.
FROM node:24-slim
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates && rm -rf /var/lib/apt/lists/*
ENV WRANGLER_SEND_METRICS=false CI=true
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY wrangler.jsonc tsconfig.json ./
COPY migrations ./migrations
COPY src ./src
COPY public ./public
RUN mkdir /state && chown -R node:node /app /state
USER node
VOLUME /state
EXPOSE 3300
CMD ["sh", "-c", "npx wrangler d1 migrations apply daura-quiz --local --persist-to /state && exec npx wrangler dev --ip 0.0.0.0 --port 3300 --persist-to /state --var ENVIRONMENT:local FIRST_ADMIN_EMAIL:admin@example.com"]
