# PA#5 load test as a container: no mounts, network only, input from environment variables.
# Build: docker build -t leetkob-load load
# Run:   see load/README.md
FROM node:22.21.1-alpine3.22
WORKDIR /app
COPY run.mjs ./
USER node
ENTRYPOINT ["node", "/app/run.mjs"]
