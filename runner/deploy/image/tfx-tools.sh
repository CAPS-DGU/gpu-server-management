#!/bin/sh
# Everyday tools of every work image, and the CUDA compiler for the images that carry the default packages.
#   tfx-tools.sh none|ml
# Both Dockerfiles run this as a layer of its own after the large PyTorch layer, so a change in the list does not
# rebuild that layer or send it to the GPU servers again.
set -eu
packages=${1:-none}
# The CUDA release of the PyTorch build in these images (cu130). Change both together.
CUDA=13-0
REPO=https://developer.download.nvidia.com/compute/cuda/repos

. /etc/os-release
if command -v apt-get >/dev/null; then
	export DEBIAN_FRONTEND=noninteractive
	apt-get update
	apt-get install -y --no-install-recommends \
		sudo htop tmux vim git git-lfs curl wget rsync zip unzip tree jq file less nano bash-completion \
		build-essential cmake pkg-config ca-certificates gnupg openssh-client \
		iproute2 iputils-ping net-tools lsof psmisc ncdu libgl1 libglib2.0-0
	# Debian keeps nvtop in "contrib" (free software that works with the non-free driver).
	if ! apt-get install -y --no-install-recommends nvtop; then
		sed -i 's/^Components: main$/Components: main contrib/' /etc/apt/sources.list.d/debian.sources 2>/dev/null || true
		apt-get update
		apt-get install -y --no-install-recommends nvtop || echo "tfx-tools: no nvtop in the repositories of $PRETTY_NAME"
	fi
	if [ "$packages" = ml ]; then
		# ubuntu2404, ubuntu2204, debian12
		dist="$ID$(echo "$VERSION_ID" | tr -d .)"
		curl -fsSL -o /tmp/cuda-keyring.deb "$REPO/$dist/x86_64/cuda-keyring_1.1-1_all.deb"
		dpkg -i /tmp/cuda-keyring.deb
		rm /tmp/cuda-keyring.deb
		apt-get update
		apt-get install -y --no-install-recommends "cuda-minimal-build-$CUDA"
	fi
	rm -rf /var/lib/apt/lists/*
else
	# Red Hat UBI: only what the UBI repositories carry (see the note in os/Dockerfile). A tool they do not carry
	# is left out and named in the build log.
	dnf install -y --setopt=install_weak_deps=False sudo git wget rsync zip unzip file less nano cmake
	for p in tmux vim-enhanced git-lfs tree jq bash-completion pkgconf-pkg-config iproute iputils net-tools lsof \
		psmisc mesa-libGL glib2 htop nvtop ncdu; do
		dnf install -y --setopt=install_weak_deps=False "$p" || echo "tfx-tools: no $p in the UBI repositories"
	done
	if [ "$packages" = ml ]; then
		dist="rhel${VERSION_ID%%.*}"
		curl -fsSL -o /etc/yum.repos.d/cuda.repo "$REPO/$dist/x86_64/cuda-$dist.repo"
		dnf install -y --setopt=install_weak_deps=False "cuda-minimal-build-$CUDA"
	fi
	dnf clean all
fi

if [ "$packages" = ml ]; then
	test -x /usr/local/cuda/bin/nvcc
	# Login shells reset PATH; builds of CUDA extensions look for CUDA_HOME.
	printf '%s\n' 'export CUDA_HOME=/usr/local/cuda' 'case ":$PATH:" in *:/usr/local/cuda/bin:*) ;; *) PATH=/usr/local/cuda/bin:$PATH ;; esac' \
		>/etc/profile.d/cuda.sh
fi

# An instance has one user. sudo works only where the runner starts the instance with the privileges for it;
# elsewhere the kernel refuses it (no-new-privileges). The GPU limits are environment variables, so sudo keeps them:
# a program started with sudo stays inside the same share.
cat >/etc/sudoers.d/tfx <<'SUDOERS'
Defaults env_keep += "CUDA_* LIBCUDA_* NVIDIA_* GPU_CORE_* TFX_* PYTORCH_* TORCH_HOME CUBLAS_WORKSPACE_CONFIG MASTER_ADDR MASTER_PORT"
ALL ALL=(ALL:ALL) NOPASSWD: ALL
SUDOERS
chmod 0440 /etc/sudoers.d/tfx
visudo -cf /etc/sudoers.d/tfx
