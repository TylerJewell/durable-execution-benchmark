# The command-line tools that the published setup scripts need, at the versions they pin.
FROM ubuntu:24.04
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates curl git gettext-base unzip jq python3 procps openssl \
 && rm -rf /var/lib/apt/lists/*
COPY --from=docker:29-cli /usr/local/bin/docker /usr/local/bin/docker
COPY --from=docker:29-cli /usr/local/libexec/docker/cli-plugins/docker-buildx /usr/local/libexec/docker/cli-plugins/docker-buildx
COPY --from=amazon/aws-cli:2.38.6 /usr/local/aws-cli /usr/local/aws-cli
RUN ln -s /usr/local/aws-cli/v2/current/bin/aws /usr/local/bin/aws
RUN git clone -q https://github.com/restatedev/durable-execution-benchmark /published && git -C /published checkout -q 33562be \
 && bash /published/setup/tools.sh
ENV PATH=/root/.local/bin:$PATH
