# Work image for tfx-runner sessions. Same base and packages as the image
# used in the HAMi validation (tfx-workload), plus a non-root sshd for
# interactive sessions.
FROM pytorch/pytorch:2.13.0-cuda13.0-cudnn9-runtime

ENV PIP_BREAK_SYSTEM_PACKAGES=1 \
    CUBLAS_WORKSPACE_CONFIG=:4096:8 \
    PYTHONUNBUFFERED=1 \
    TORCH_HOME=/data/torch \
    PYTORCH_CUDA_ALLOC_CONF=backend:native \
    SHELL=/bin/bash

RUN apt-get update \
 && apt-get install -y --no-install-recommends openssh-server openssh-sftp-server \
 && rm -rf /var/lib/apt/lists/* /etc/ssh/ssh_host_* \
 && pip install --no-cache-dir numpy nvidia-ml-py \
    jupyterlab==4.6.6 jupyter-server-proxy==4.6.1 tensorboard==2.21.0

COPY tfx-entry.sh /usr/local/bin/tfx-entry
# 저장소에서 실행 권한이 빠져도 진입점이 실행되게 한다
RUN chmod 0755 /usr/local/bin/tfx-entry
ENTRYPOINT ["/usr/local/bin/tfx-entry"]
