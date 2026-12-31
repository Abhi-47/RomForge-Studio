"""Persistent build job manager with live log streaming and RamWatchdog integration."""

from __future__ import annotations

import json
import os
import queue
import re
import signal
import subprocess
import threading
import time
import uuid
from collections import deque
from dataclasses import dataclass, field
from pathlib import Path

from .config import get_jobs_dir
from .ram_guard import RamWatchdog, WatchdogConfig

ANSI_ESCAPE_RE = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")


@dataclass
class BuildJob:
    job_id: str
    kind: str
    title: str
    cwd: str
    status: str = "queued"
    status_reason: str = ""
    pid: int | None = None
    pgid: int | None = None
    exit_code: int | None = None
    created_at: int = field(default_factory=lambda: int(time.time()))
    started_at: int | None = None
    finished_at: int | None = None
    artifacts: list[str] = field(default_factory=list)
    log_path: str = ""
    _lines: deque[str] = field(default_factory=lambda: deque(maxlen=4000))
    _subscribers: set[queue.Queue[str | None]] = field(default_factory=set)
    _watchdog: RamWatchdog | None = None
    _proc: subprocess.Popen[bytes] | None = None

    def to_dict(self) -> dict[str, object]:
        return {
            "job_id": self.job_id,
            "kind": self.kind,
            "title": self.title,
            "cwd": self.cwd,
            "status": self.status,
            "status_reason": self.status_reason,
            "pid": self.pid,
            "exit_code": self.exit_code,
            "created_at": self.created_at,
            "started_at": self.started_at,
            "finished_at": self.finished_at,
            "artifacts": self.artifacts,
            "log_path": self.log_path,
            "line_count": len(self._lines),
        }


class JobManager:
    """Runs build scripts safely in isolated process groups with SSE streaming."""

    def __init__(self, jobs_dir: Path | None = None) -> None:
        self._jobs_dir = jobs_dir or get_jobs_dir()
        self._jobs_dir.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._jobs: dict[str, BuildJob] = {}
        self._load_persisted()

    def _load_persisted(self) -> None:
        for meta_file in sorted(self._jobs_dir.glob("*.json")):
            try:
                data = json.loads(meta_file.read_text(encoding="utf-8"))
                job = BuildJob(
                    job_id=data["job_id"],
                    kind=data["kind"],
                    title=data["title"],
                    cwd=data["cwd"],
                    status="interrupted" if data.get("status") in ("running", "paused_ram", "paused_thermal", "paused_manual") else data.get("status", "unknown"),
                    status_reason=data.get("status_reason", ""),
                    pid=data.get("pid"),
                    exit_code=data.get("exit_code"),
                    created_at=int(data.get("created_at", 0)),
                    started_at=data.get("started_at"),
                    finished_at=data.get("finished_at"),
                    artifacts=list(data.get("artifacts", [])),
                    log_path=data.get("log_path", ""),
                )
                log_file = Path(job.log_path)
                if log_file.exists():
                    tail = log_file.read_text(encoding="utf-8", errors="replace").splitlines()[-800:]
                    job._lines.extend(tail)
                self._jobs[job.job_id] = job
            except (OSError, KeyError, ValueError, json.JSONDecodeError):
                continue

    def _persist(self, job: BuildJob) -> None:
        meta_path = self._jobs_dir / f"{job.job_id}.json"
        meta_path.write_text(json.dumps(job.to_dict(), indent=2), encoding="utf-8")

    def list_jobs(self) -> list[dict[str, object]]:
        with self._lock:
            items = sorted(self._jobs.values(), key=lambda j: j.created_at, reverse=True)
            return [j.to_dict() for j in items]

    def get_job(self, job_id: str) -> BuildJob | None:
        with self._lock:
            return self._jobs.get(job_id)

    def get_logs(self, job_id: str, tail: int = 400) -> list[str]:
        job = self.get_job(job_id)
        if not job:
            return []
        with self._lock:
            lines = list(job._lines)
        return lines[-max(1, min(4000, tail)):]

    def subscribe(self, job_id: str, tail: int = 400) -> tuple[list[str], queue.Queue[str | None]] | None:
        job = self.get_job(job_id)
        if not job:
            return None
        q: queue.Queue[str | None] = queue.Queue(maxsize=1024)
        with self._lock:
            snapshot = list(job._lines)[-max(1, min(4000, tail)):]
            if job.status in ("completed", "failed", "cancelled", "interrupted"):
                q.put(None)
            else:
                job._subscribers.add(q)
        return snapshot, q

    def unsubscribe(self, job_id: str, q: queue.Queue[str | None]) -> None:
        job = self.get_job(job_id)
        if not job:
            return
        with self._lock:
            job._subscribers.discard(q)

    def start_script_job(
        self,
        kind: str,
        title: str,
        script_text: str,
        cwd: str,
        env_overrides: dict[str, str] | None = None,
        watchdog_cfg: WatchdogConfig | None = None,
    ) -> BuildJob:
        job_id = uuid.uuid4().hex[:12]
        work_dir = Path(cwd)
        work_dir.mkdir(parents=True, exist_ok=True)
        log_path = self._jobs_dir / f"{job_id}.log"
        script_path = self._jobs_dir / f"{job_id}.sh"
        script_path.write_text(script_text, encoding="utf-8")
        os.chmod(script_path, 0o700)

        job = BuildJob(
            job_id=job_id,
            kind=kind,
            title=title,
            cwd=str(work_dir),
            status="running",
            started_at=int(time.time()),
            log_path=str(log_path),
        )
        with self._lock:
            self._jobs[job_id] = job
            self._persist(job)

        env = os.environ.copy()
        if env_overrides:
            env.update(env_overrides)

        thread = threading.Thread(
            target=self._run_job_thread,
            args=(job, script_path, env, watchdog_cfg or WatchdogConfig()),
            name=f"romforge-job-{job_id}",
            daemon=True,
        )
        thread.start()
        return job

    def _emit_line(self, job: BuildJob, raw_line: str, log_fp) -> None:
        clean = ANSI_ESCAPE_RE.sub("", raw_line).rstrip("\r\n")
        if clean.startswith("[ARTIFACT] "):
            artifact_path = clean[len("[ARTIFACT] "):].strip()
            if artifact_path and artifact_path not in job.artifacts:
                job.artifacts.append(artifact_path)
        log_fp.write(clean + "\n")
        log_fp.flush()
        with self._lock:
            job._lines.append(clean)
            for q in list(job._subscribers):
                try:
                    q.put_nowait(clean)
                except queue.Full:
                    pass

    def _run_job_thread(
        self,
        job: BuildJob,
        script_path: Path,
        env: dict[str, str],
        watchdog_cfg: WatchdogConfig,
    ) -> None:
        with open(job.log_path, "a", encoding="utf-8", errors="replace") as log_fp:
            proc = subprocess.Popen(
                ["bash", str(script_path)],
                cwd=job.cwd,
                env=env,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                start_new_session=True,
            )
            with self._lock:
                job._proc = proc
                job.pid = proc.pid
                try:
                    job.pgid = os.getpgid(proc.pid)
                except OSError:
                    job.pgid = proc.pid
                self._persist(job)

            def on_watchdog_state(new_status: str, reason: str) -> None:
                with self._lock:
                    if job.status not in ("completed", "failed", "cancelled"):
                        job.status = new_status
                        job.status_reason = reason
                        self._persist(job)

            watchdog = RamWatchdog(
                pgid=job.pgid or proc.pid,
                cfg=watchdog_cfg,
                on_log=lambda msg: self._emit_line(job, msg, log_fp),
                on_state_change=on_watchdog_state,
            )
            with self._lock:
                job._watchdog = watchdog
            watchdog.start()

            try:
                assert proc.stdout is not None
                for raw in iter(proc.stdout.readline, b""):
                    self._emit_line(job, raw.decode("utf-8", errors="replace"), log_fp)
                rc = proc.wait()
            finally:
                watchdog.stop()
                with self._lock:
                    job.exit_code = rc
                    if job.status != "cancelled":
                        job.status = "completed" if rc == 0 else "failed"
                        job.status_reason = "Finished successfully" if rc == 0 else f"Exited with code {rc}"
                    job.finished_at = int(time.time())
                    self._persist(job)
                    for q in list(job._subscribers):
                        try:
                            q.put_nowait(None)
                        except queue.Full:
                            pass
                    job._subscribers.clear()

    def pause_job(self, job_id: str) -> tuple[bool, str]:
        job = self.get_job(job_id)
        if not job or not job._watchdog:
            return False, "Active job not found"
        ok = job._watchdog.manual_pause()
        if ok:
            with self._lock:
                job.status = "paused_manual"
                job.status_reason = "Paused manually by user"
                self._persist(job)
        return ok, "Paused" if ok else "Failed to pause process group"

    def resume_job(self, job_id: str) -> tuple[bool, str]:
        job = self.get_job(job_id)
        if not job or not job._watchdog:
            return False, "Active job not found"
        ok = job._watchdog.manual_resume()
        if ok:
            with self._lock:
                job.status = "running"
                job.status_reason = "Resumed manually"
                self._persist(job)
        return ok, "Resumed" if ok else "Failed to resume process group"

    def cancel_job(self, job_id: str) -> tuple[bool, str]:
        job = self.get_job(job_id)
        if not job or not job.pgid:
            return False, "Active job not found"
        try:
            # Ensure process group is awake before SIGTERM so suspended compilers exit cleanly.
            try:
                os.killpg(job.pgid, signal.SIGCONT)
            except OSError:
                pass
            os.killpg(job.pgid, signal.SIGTERM)
            with self._lock:
                job.status = "cancelled"
                job.status_reason = "Cancelled by user"
                self._persist(job)
            return True, "Sent SIGTERM to build process group"
        except ProcessLookupError:
            return False, "Process group already exited"
        except OSError as exc:
            return False, str(exc)
