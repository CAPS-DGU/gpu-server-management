package gpu

import (
	"context"
	"errors"
	"fmt"
	"sync"

	"github.com/NVIDIA/go-nvml/pkg/nvml"
)

// NVML is the production Reader. go-nvml loads libnvidia-ml.so.1 at runtime.
type NVML struct {
	mu      sync.Mutex
	handles map[string]nvml.Device
}

func nvErr(op string, r nvml.Return) error {
	if r == nvml.SUCCESS {
		return nil
	}
	return fmt.Errorf("nvml %s: %s", op, nvml.ErrorString(r))
}

func OpenNVML() (*NVML, error) {
	if err := nvErr("init", nvml.Init()); err != nil {
		return nil, err
	}
	return &NVML{handles: map[string]nvml.Device{}}, nil
}

func (n *NVML) Close() error { return nvErr("shutdown", nvml.Shutdown()) }

func (n *NVML) DriverVersion() (string, error) {
	v, r := nvml.SystemGetDriverVersion()
	return v, nvErr("driver version", r)
}

func (n *NVML) Devices() ([]Device, error) {
	cnt, r := nvml.DeviceGetCount()
	if err := nvErr("device count", r); err != nil {
		return nil, err
	}
	out := make([]Device, 0, cnt)
	n.mu.Lock()
	defer n.mu.Unlock()
	for i := 0; i < cnt; i++ {
		h, r := nvml.DeviceGetHandleByIndex(i)
		if err := nvErr("handle", r); err != nil {
			return nil, err
		}
		uuid, r := h.GetUUID()
		if err := nvErr("uuid", r); err != nil {
			return nil, err
		}
		name, r := h.GetName()
		if err := nvErr("name", r); err != nil {
			return nil, err
		}
		d := Device{Index: i, UUID: uuid, Name: name}
		if m, r := h.GetMemoryInfo_v2(); r == nvml.SUCCESS {
			d.TotalMiB, d.ReservedMiB, d.UsedMiB, d.FreeMiB = toMiB(m.Total), toMiB(m.Reserved), toMiB(m.Used), toMiB(m.Free)
		} else {
			m1, r := h.GetMemoryInfo()
			if err := nvErr("memory info", r); err != nil {
				return nil, err
			}
			d.TotalMiB, d.UsedMiB, d.FreeMiB = toMiB(m1.Total), toMiB(m1.Used), toMiB(m1.Free)
		}
		n.handles[uuid] = h
		out = append(out, d)
	}
	return out, nil
}

func (n *NVML) handle(uuid string) (nvml.Device, error) {
	n.mu.Lock()
	h, ok := n.handles[uuid]
	n.mu.Unlock()
	if ok {
		return h, nil
	}
	h, r := nvml.DeviceGetHandleByUUID(uuid)
	if err := nvErr("handle by uuid", r); err != nil {
		return nil, err
	}
	n.mu.Lock()
	n.handles[uuid] = h
	n.mu.Unlock()
	return h, nil
}

func (n *NVML) Processes(uuid string) ([]Process, error) {
	h, err := n.handle(uuid)
	if err != nil {
		return nil, err
	}
	ps, r := h.GetComputeRunningProcesses()
	if err := nvErr("compute processes", r); err != nil {
		return nil, err
	}
	out := make([]Process, 0, len(ps))
	for _, p := range ps {
		out = append(out, Process{PID: int(p.Pid), UsedMiB: toMiB(p.UsedGpuMemory)})
	}
	return out, nil
}

func (n *NVML) WatchXid(ctx context.Context, fn func(XidEvent)) error {
	set, r := nvml.EventSetCreate()
	if err := nvErr("event set", r); err != nil {
		return err
	}
	defer set.Free()
	devs, err := n.Devices()
	if err != nil {
		return err
	}
	registered := 0
	for _, d := range devs {
		h, err := n.handle(d.UUID)
		if err != nil {
			return err
		}
		if r := h.RegisterEvents(nvml.EventTypeXidCriticalError, set); r == nvml.SUCCESS {
			registered++
		}
	}
	if registered == 0 {
		return errors.New("nvml: no device supports Xid events")
	}
	for ctx.Err() == nil {
		e, r := set.Wait(1000)
		if r == nvml.ERROR_TIMEOUT {
			continue
		}
		if r != nvml.SUCCESS {
			return nvErr("event wait", r)
		}
		if e.EventType&nvml.EventTypeXidCriticalError == 0 {
			continue
		}
		uuid, _ := e.Device.GetUUID()
		fn(XidEvent{UUID: uuid, Xid: e.EventData})
	}
	return nil
}
