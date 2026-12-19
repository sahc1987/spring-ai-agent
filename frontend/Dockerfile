# Build the React app, then serve it with Nginx, which also forwards /api to the backend (one origin, no CORS).
FROM node:24.24.0-alpine3.25 AS build
WORKDIR /src
COPY package.json package-lock.json ./
# No package install scripts: the build needs none, and they are a supply-chain risk.
RUN npm ci --ignore-scripts
COPY . .
RUN npm run build

# The unprivileged image runs Nginx as a non-root user, so it listens on 8080 instead of 80.
FROM nginxinc/nginx-unprivileged:1.31.7-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/dist /usr/share/nginx/html
