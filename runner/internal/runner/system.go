package runner

import (
	"context"
	"errors"
	"strconv"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/sysstate"
)

// Keeping the system of an instance with sudo between runs.
//
// An instance always starts from its image. When one that has sudo and a NAS
// home ends, what its user changed outside the home (packages, files under
// /etc, /usr, /opt …) is saved from the stopped container and copied to the
// NAS; the next instance of that home gets it copied in before it starts, on
// whichever node it runs. internal/sysstate packs and copies.
//
// The end of such a session is reported only when its system is on the NAS.
// Until then the backend shows the instance as stopping, and it lets no other
// instance of that home start: a start on another node never misses the
// system and never overwrites it with an older one.

// System is what the runner needs of sysstate.Store.
type System interface {
	Save(ctx context.Context, m sysstate.Meta, containerID string, skip []string) (sysstate.Meta, error)
	Restore(ctx context.Context, home, homeID, image, imageID, containerID string) (*sysstate.Restored, string, error)
	Deletions(ctx context.Context, containerID string, paths []string) error
	Pending() []sysstate.Meta
	Upload(ctx context.Context, home string) error
	Delete(home string) error
	Trim()
}

const (
	// systemSaveTimeout bounds packing and uploading one system. The largest
	// one allowed (a few GiB) takes a few minutes on the test nodes.
	systemSaveTimeout = 30 * time.Minute
	keepInterval      = 2 * time.Minute
)

func (r *Runner) keepsSystem(s *session) bool {
	return r.d.System != nil && s.sudo && s.home != "" && s.homeID != ""
}

// sessionSeq orders the sessions of one home: the number at the end of the
// session id (the backend's instance id), 0 without one.
func sessionSeq(id string) int64 {
	i := len(id)
	for i > 0 && id[i-1] >= '0' && id[i-1] <= '9' {
		i--
	}
	n, _ := strconv.ParseInt(id[i:], 10, 64)
	return n
}

// saveSystem saves the system of an ended session from its stopped
// container, copies it to the NAS and removes the container. done is false
// when the runner is shutting down: the container stays, and the next run of
// the runner finishes the session again.
func (r *Runner) saveSystem(parent context.Context, s *session, ins *dockerapi.ContainerJSON, reason string) (info *api.SystemInfo, done bool) {
	ctx, cancel := context.WithTimeout(parent, systemSaveTimeout)
	defer cancel()
	began := time.Now()
	info = &api.SystemInfo{}
	if reason == api.EndSystemFull {
		// Stopped for a full system layer. Saving that would stop the next
		// instance the same way, so the system saved before stays.
		info.Outcome = api.SystemFull
	} else {
		skip := make([]string, 0, len(ins.Mounts))
		for _, m := range ins.Mounts {
			skip = append(skip, m.Destination)
		}
		m, err := r.d.System.Save(ctx, sysstate.Meta{
			Home: s.home, HomeID: s.homeID, Seq: sessionSeq(s.id), Image: ins.Config.Image, ImageID: ins.Image,
		}, ins.ID, skip)
		switch {
		case err == nil:
			info.Outcome, info.Bytes, info.ArchiveBytes = api.SystemSaved, m.Bytes, m.ArchiveBytes
			if err := r.d.System.Upload(ctx, s.home); err == nil {
				info.OnNAS = true
			} else if parent.Err() == nil {
				// It stays on this node; keepLoop tries again.
				r.log.Warn("saved system not copied to the NAS", "session", s.id, "home", s.home, "err", err)
				r.event(api.Event{Kind: api.EvStorage, SessionID: s.id, Message: "saved system of " + s.home + " is not on the NAS yet: " + err.Error()})
			}
		case errors.Is(err, sysstate.ErrTooLarge):
			info.Outcome = api.SystemTooLarge
			r.log.Warn("system changes too large to keep", "session", s.id, "home", s.home)
		default:
			info.Outcome = api.SystemFailed
			if parent.Err() == nil {
				r.log.Error("saving the system failed", "session", s.id, "home", s.home, "err", err)
				r.event(api.Event{Kind: api.EvStorage, SessionID: s.id, Message: "system of " + s.home + " could not be saved: " + err.Error()})
			}
		}
	}
	if parent.Err() != nil {
		return nil, false
	}
	if err := r.d.Docker.Remove(context.WithoutCancel(ctx), ins.ID); err != nil {
		r.log.Warn("remove container", "session", s.id, "err", err)
	}
	info.Seconds = time.Since(began).Seconds()
	r.log.Info("system of the session", "session", s.id, "home", s.home, "outcome", info.Outcome,
		"mib", info.Bytes>>20, "archive_mib", info.ArchiveBytes>>20, "on_nas", info.OnNAS, "seconds", int(info.Seconds))
	return info, true
}

// restoreSystem copies the saved system of the session's home into its
// container, which is created and not started. deleted lists the paths to
// remove once it runs (removeDeleted).
func (r *Runner) restoreSystem(ctx context.Context, s *session, image string) (info *api.SystemInfo, deleted []string, err error) {
	began := time.Now()
	ins, err := r.d.Docker.Inspect(ctx, s.containerID)
	if err != nil {
		return nil, nil, err
	}
	rs, note, err := r.d.System.Restore(ctx, s.home, s.homeID, image, ins.Image, s.containerID)
	if err != nil {
		return nil, nil, err
	}
	info = &api.SystemInfo{Outcome: api.SystemNone}
	switch {
	case note == sysstate.NoteImage:
		info.Outcome = api.SystemImageChanged
	case rs != nil:
		info.Outcome, info.Bytes, info.ArchiveBytes, info.OnNAS = api.SystemApplied, rs.Bytes, rs.ArchiveBytes, true
		deleted = rs.DeletedPaths
	}
	info.Seconds = time.Since(began).Seconds()
	if info.Outcome != api.SystemNone {
		r.log.Info("saved system", "session", s.id, "home", s.home, "outcome", info.Outcome, "mib", info.Bytes>>20, "seconds", int(info.Seconds))
	}
	return info, deleted, nil
}

// removeDeleted removes what the user had deleted from the image, which a
// copy into the container cannot express. The container runs by now; the
// user cannot connect before the session is reported ready.
func (r *Runner) removeDeleted(ctx context.Context, s *session, paths []string) {
	if len(paths) == 0 {
		return
	}
	if err := r.d.System.Deletions(ctx, s.containerID, paths); err != nil {
		r.log.Warn("deleted system files not removed again", "session", s.id, "err", err)
		r.event(api.Event{Kind: api.EvStorage, SessionID: s.id, Message: "files deleted from the system of " + s.home + " are back: " + err.Error()})
	}
}

// keepLoop copies to the NAS the saved systems that could not be copied when
// their instance ended (the NAS was away).
func (r *Runner) keepLoop(ctx context.Context) {
	if r.d.System == nil {
		return
	}
	t := time.NewTicker(keepInterval)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
			r.KeepOnce(ctx)
		}
	}
}

func (r *Runner) KeepOnce(ctx context.Context) {
	for _, m := range r.d.System.Pending() {
		if err := r.d.System.Upload(ctx, m.Home); err != nil {
			r.warnLimited("system-upload", "saved system not copied to the NAS", "home", m.Home, "err", err)
		}
	}
	r.d.System.Trim()
}
