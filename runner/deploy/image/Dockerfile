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

# JupyterLab을 처음 열 때마다 나오는 "Jupyter 공식 소식을 받을까요?" 알림을 끈다(모든 사용자에게 같은 기본값).
# 영어 질문과 개인정보 처리방침 링크가 처음 쓰는 학생을 멈춰 세웠고, 인스턴스는 바깥 소식을 받을 필요가 없다.
# 설정은 JupyterLab의 파일이 실제로 설치된 디렉터리에 둔다(pip는 /usr/local/share/jupyter/lab에 설치한다).
# sys.prefix(/usr) 아래에 /usr/share/jupyter/lab을 만들면 JupyterLab이 그 디렉터리를 애플리케이션 디렉터리로 선택하고,
# 설정만 들어 있으므로 "JupyterLab application assets not found" 오류를 표시한다.
RUN set -eux; d="$(jupyter lab path | sed -n 's/^Application directory: *//p')"; test -f "$d/static/index.html"; \
    mkdir -p "$d/settings"; \
    printf '%s\n' '{"@jupyterlab/apputils-extension:notification": {"fetchNews": "false", "checkForUpdates": false}}' \
    > "$d/settings/overrides.json"

# 누구나 쓰는 도구(htop, nvtop, tmux, vim, git 등)와 CUDA 컴파일러(nvcc)를 PyTorch 계층 다음의 별도 계층으로 설치한다.
# 목록은 tfx-tools.sh 한 곳에 있고 os/Dockerfile도 같은 스크립트를 실행한다.
COPY tfx-tools.sh /tmp/tfx-tools.sh
RUN sh /tmp/tfx-tools.sh ml && rm /tmp/tfx-tools.sh
ENV CUDA_HOME=/usr/local/cuda \
    LANG=C.UTF-8

# Runner가 이 이미지를 sudo를 쓸 수 있는 방식(root로 시작해 진입점이 사용자로 바꿈)으로 시작해도 된다는 표시다.
# 이 표시가 없는 이전 이미지는 지금까지와 같은 방식으로만 시작한다.
LABEL tfx.sudo="1"

COPY tfx-entry.sh /usr/local/bin/tfx-entry
# 저장소에서 실행 권한이 빠져도 진입점이 실행되게 한다
RUN chmod 0755 /usr/local/bin/tfx-entry
ENTRYPOINT ["/usr/local/bin/tfx-entry"]
