# syntax=docker/dockerfile:1
FROM node:26-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginxinc/nginx-unprivileged:stable-alpine
# Lets nginx look the backend up again after a deploy moves it.
ENV NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1
# The load balancer's address range, if one sits in front. The default trusts no one outside this container.
ENV TRUSTED_PROXY_CIDR=127.0.0.1/32
COPY nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 8080
HEALTHCHECK --interval=5s --timeout=3s --start-period=10s --retries=5 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/ || exit 1
