"""tfx-runner probe. Runs inside the work image under the same HAMi injection
as user sessions, with one device visible and CUDA_DEVICE_MEMORY_LIMIT set.

  probe.py calibrate   context debit, usable memory before/after warm-up
  probe.py smoke       limit honoured, OOM catchable, compute after OOM

Prints one line "TFX-PROBE <json>" on stdout. The host samples physical
usage with NVML while this runs; nothing here trusts in-container NVML.
"""
import json
import sys
import time

CHUNK = 32 << 20  # 32 MiB allocation step: fine enough to locate the limit
HOLD = 1.5        # seconds to hold the full share so the host sampler sees the peak


def emit(obj):
    print("TFX-PROBE " + json.dumps(obj, sort_keys=True), flush=True)


def fill(torch, dev):
    """Allocate 32 MiB blocks until a catchable OOM. Returns MiB obtained."""
    oom = getattr(torch, "OutOfMemoryError", torch.cuda.OutOfMemoryError)
    blocks = []
    try:
        while True:
            blocks.append(torch.empty(CHUNK, dtype=torch.uint8, device=dev))
    except oom:
        pass
    torch.cuda.synchronize(dev)
    time.sleep(HOLD)
    n = len(blocks)
    del blocks
    torch.cuda.synchronize(dev)
    torch.cuda.empty_cache()
    return n * 32


def warm_up(torch, dev):
    """cuBLAS, cuDNN and one training step, so their workspaces exist."""
    torch.backends.cudnn.benchmark = False
    a = torch.randn(1024, 1024, device=dev)
    (a @ a).sum().item()
    x = torch.randn(8, 3, 64, 64, device=dev)
    model = torch.nn.Sequential(
        torch.nn.Conv2d(3, 16, 3, padding=1),
        torch.nn.ReLU(),
        torch.nn.Flatten(),
        torch.nn.Linear(16 * 64 * 64, 10),
    ).to(dev)
    opt = torch.optim.SGD(model.parameters(), lr=0.01)
    for _ in range(3):
        opt.zero_grad()
        model(x).sum().backward()
        opt.step()
    torch.cuda.synchronize(dev)
    del a, x, model, opt
    torch.cuda.empty_cache()


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else "calibrate"
    out = {"mode": mode}
    try:
        import torch
    except Exception as e:  # image without torch
        emit({"mode": mode, "error": "import torch: %s" % e})
        return 2
    if not torch.cuda.is_available():
        emit({"mode": mode, "error": "CUDA not available in container"})
        return 2
    dev = torch.device("cuda:0")
    torch.empty(1, device=dev)  # create the context
    torch.cuda.synchronize(dev)
    free, total = torch.cuda.mem_get_info(dev)
    props = torch.cuda.get_device_properties(dev)
    out.update(
        total_mib=total >> 20,
        free_after_ctx_mib=free >> 20,
        sm_count=props.multi_processor_count,
        max_threads_per_sm=props.max_threads_per_multi_processor,
        torch=torch.__version__,
        cuda=torch.version.cuda,
    )
    if mode == "calibrate":
        torch.cuda.empty_cache()
        out["usable_cold_mib"] = fill(torch, dev)
        warm_up(torch, dev)
        out["usable_warm_mib"] = fill(torch, dev)
    elif mode == "smoke":
        got = fill(torch, dev)
        out["usable_mib"] = got
        out["limit_ok"] = 0 < got <= (total >> 20)
        a = torch.arange(256 * 256, device=dev, dtype=torch.float32).reshape(256, 256)
        eye = torch.eye(256, device=dev)
        out["compute_after_oom_ok"] = bool(torch.equal(a @ eye, a))
    else:
        out["error"] = "unknown mode"
        emit(out)
        return 2
    emit(out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
