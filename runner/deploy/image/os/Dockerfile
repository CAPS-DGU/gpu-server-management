# Work images for other distributions, with or without the default packages.
#   BASE      the distribution image (ubuntu:24.04, ubuntu:22.04, debian:12, registry.access.redhat.com/ubi9/ubi)
#   PACKAGES  "none": the operating system, Python and everyday tools
#             "ml":   also PyTorch (CUDA), JupyterLab and TensorBoard, the same versions as the default image
# The default image (Ubuntu 24.04 with the packages) is ../Dockerfile and stays as it is.
#
# What every image needs for the runner: /usr/sbin/sshd and ssh-keygen (tfx-entry), a shell, and a C library no older
# than glibc 2.17 (the HAMi library is preloaded into every process). JupyterLab starts only when it is installed.
ARG BASE=ubuntu:24.04
FROM ${BASE}

ARG PACKAGES=none
ENV PIP_BREAK_SYSTEM_PACKAGES=1 \
    PYTHONUNBUFFERED=1 \
    SHELL=/bin/bash

# The Red Hat image uses only packages from the UBI repositories (its licence allows redistribution on that condition).
RUN set -eux; \
    if command -v apt-get >/dev/null; then \
      export DEBIAN_FRONTEND=noninteractive; \
      apt-get update; \
      apt-get install -y --no-install-recommends ca-certificates openssh-server openssh-sftp-server \
        python3 python3-pip python3-venv python3-dev build-essential git curl wget less vim-tiny nano tmux rsync unzip procps; \
      rm -rf /var/lib/apt/lists/*; \
    else \
      dnf install -y --setopt=install_weak_deps=False openssh-server openssh-clients \
        python3.12 python3.12-pip python3.12-devel gcc gcc-c++ make git wget less vim-minimal nano rsync unzip procps-ng findutils tar; \
      ln -sf /usr/bin/python3.12 /usr/local/bin/python3; ln -sf /usr/bin/python3.12 /usr/local/bin/python; \
      ln -sf /usr/bin/pip3.12 /usr/local/bin/pip3; ln -sf /usr/bin/pip3.12 /usr/local/bin/pip; \
      dnf clean all; \
    fi; \
    command -v python >/dev/null || ln -s "$(command -v python3)" /usr/local/bin/python; \
    rm -f /etc/ssh/ssh_host_*; \
    test -x /usr/sbin/sshd

# The settings go where JupyterLab's own files are. With the distribution's Python that is /usr/local/share/jupyter/lab
# (pip installs there) although sys.prefix is /usr; creating /usr/share/jupyter/lab would make JupyterLab look there and
# find nothing ("JupyterLab application assets not found").
RUN set -eux; \
    if [ "$PACKAGES" = "ml" ]; then \
      python3 -m pip install --no-cache-dir --upgrade pip; \
      python3 -m pip install --no-cache-dir torch==2.13.0 --index-url https://download.pytorch.org/whl/cu130 --extra-index-url https://pypi.org/simple; \
      python3 -m pip install --no-cache-dir numpy nvidia-ml-py jupyterlab==4.6.6 jupyter-server-proxy==4.6.1 tensorboard==2.21.0; \
      d="$(jupyter lab path | sed -n 's/^Application directory: *//p')"; test -f "$d/static/index.html"; \
      d="$d/settings"; mkdir -p "$d"; \
      printf '%s\n' '{"@jupyterlab/apputils-extension:notification": {"fetchNews": "false", "checkForUpdates": false}}' > "$d/overrides.json"; \
    fi

# Everyday tools (htop, nvtop, tmux, vim, git, ...) and, with PACKAGES=ml, the CUDA compiler (nvcc), as a layer of its
# own after the PyTorch layer. The list is in tfx-tools.sh, the same script the default image runs.
COPY tfx-tools.sh /tmp/tfx-tools.sh
RUN sh /tmp/tfx-tools.sh "$PACKAGES" && rm /tmp/tfx-tools.sh

# /usr/local/cuda exists only with PACKAGES=ml; the path entry is harmless without it.
ENV CUBLAS_WORKSPACE_CONFIG=:4096:8 \
    TORCH_HOME=/data/torch \
    PYTORCH_CUDA_ALLOC_CONF=backend:native \
    PATH=/usr/local/cuda/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
    LANG=C.UTF-8

# Tells the runner that the entry point supports the start as root that sudo needs (it switches to the user itself).
# Images without the label are started the old way only.
LABEL tfx.sudo="1"

COPY tfx-entry.sh /usr/local/bin/tfx-entry
RUN chmod 0755 /usr/local/bin/tfx-entry
ENTRYPOINT ["/usr/local/bin/tfx-entry"]
