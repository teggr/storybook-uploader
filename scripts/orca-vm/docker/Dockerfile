FROM eclipse-temurin:17-jdk-noble

ARG DEBIAN_FRONTEND=noninteractive
RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      openssh-server git curl ca-certificates unzip ffmpeg python3 sudo nodejs npm \
 && install -d -m 0755 /run/sshd \
 && curl -fsSL https://cli.github.com/packages/githubcli-archive-keyring.gpg \
      -o /usr/share/keyrings/githubcli-archive-keyring.gpg \
 && echo "deb [arch=$(dpkg --print-architecture) signed-by=/usr/share/keyrings/githubcli-archive-keyring.gpg] https://cli.github.com/packages stable main" \
      > /etc/apt/sources.list.d/github-cli.list \
 && apt-get update && apt-get install -y --no-install-recommends gh \
 && npm install -g @github/copilot \
 && rm -rf /var/lib/apt/lists/*

RUN id -u orca >/dev/null 2>&1 || useradd -m -s /bin/bash orca \
 && echo 'orca ALL=(ALL) NOPASSWD:ALL' > /etc/sudoers.d/orca \
 && install -d -m 0755 -o orca -g orca /workspace \
 && rm -f /etc/ssh/ssh_host_*

# SSH sessions don't inherit image ENV; expose the JDK through pam_env.
RUN echo "JAVA_HOME=$JAVA_HOME" >> /etc/environment \
 && echo "PATH=$JAVA_HOME/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin" >> /etc/environment

COPY entrypoint.sh /usr/local/bin/orca-docker-ssh-entrypoint
COPY credentials.py /usr/local/libexec/orca-credentials.py
RUN chmod 0755 /usr/local/bin/orca-docker-ssh-entrypoint /usr/local/libexec/orca-credentials.py \
 && rm /usr/local/bin/copilot \
 && ln -s /usr/local/libexec/orca-credentials.py /usr/local/bin/copilot \
 && ln -s /usr/local/libexec/orca-credentials.py /usr/local/bin/gh \
 && su orca -c "git config --global credential.https://github.com.helper '!gh auth git-credential'"

EXPOSE 22
ENTRYPOINT ["/usr/local/bin/orca-docker-ssh-entrypoint"]
