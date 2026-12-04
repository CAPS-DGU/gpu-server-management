GO        ?= go
VERSION   ?= $(shell git describe --always --dirty 2>/dev/null || echo dev)
LDFLAGS   := -s -w -X main.version=$(VERSION)
GOVERSION := $(shell sed -n 's/^go //p' go.mod)
# go-nvml is cgo; silence its deprecation warnings.
export CGO_ENABLED := 1
export CGO_CFLAGS  := -Wno-deprecated-declarations

.PHONY: build test race vet dist clean

build:
	$(GO) build -trimpath -ldflags '$(LDFLAGS)' -o bin/tfx-runner ./cmd/tfx-runner
	$(GO) build -trimpath -ldflags '$(LDFLAGS)' -o bin/tfx-fakecentral ./cmd/tfx-fakecentral

test:
	$(GO) test ./...

race:
	$(GO) test -race ./...

vet:
	$(GO) vet ./...

# Node binaries are linked against the oldest glibc in the fleet
# (Ubuntu 22.04 on the A6000 server), so they also run on 24.04.
dist:
	mkdir -p dist
	docker run --rm --security-opt label=disable -v $(CURDIR):/src -v tfx-gomod:/root/go/pkg/mod -w /src ubuntu:22.04 sh -ec '\
		apt-get update -qq && apt-get install -y -qq gcc curl ca-certificates git >/dev/null; \
		curl -fsSL https://go.dev/dl/go$(GOVERSION).linux-amd64.tar.gz | tar -C /usr/local -xz; \
		git config --global --add safe.directory /src; \
		CGO_ENABLED=1 CGO_CFLAGS=-Wno-deprecated-declarations /usr/local/go/bin/go build -buildvcs=false -trimpath \
			-ldflags "$(LDFLAGS)" -o dist/tfx-runner ./cmd/tfx-runner; \
		chown $(shell id -u):$(shell id -g) dist/tfx-runner'
	cp deploy/install.sh deploy/uninstall.sh deploy/pin-packages.sh deploy/tfx-runner.service deploy/config.example.json dist/
	sha256sum dist/tfx-runner

clean:
	rm -rf bin dist
