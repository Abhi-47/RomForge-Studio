"""Adaptive OOM and thermal watchdog controlling ONLY the build job's own process group."""

from __future__ import annotations

import os
import signal
import threading
import time
from dataclasses import dataclass
from typing import Callable

from .config import (
    DEFAULT_MIN_AVAIL_RAM_MB,
    DEFAULT_MIN_SWAP_FREE_MB,
    DEFAULT_THERMAL_PAUSE_C,
    DEFAULT_THERMAL_RESUME_C,
    get_workspaces_dir,
)
from .telemetry import collect_snapshot


@dataclass
class WatchdogConfig:
    min_avail_ram_mb: int = DEFAULT_MIN_AVAIL_RAM_MB
    min_swap_free_mb: int = DEFAULT_MIN_SWAP_FREE_MB
    thermal_pause_c: float = DEFAULT_THERMAL_PAUSE_C
    thermal_resume_c: float = DEFAULT_THERMAL_RESUME_C
    poll_interval_sec: float = 2.0
    enabled: bool = True


class RamWatchdog:
    """Monitors memory pressure & SoC temperature, pausing/resuming a child pgid cleanly."""

    def __init__(
        self,
        pgid: int,
        cfg: WatchdogConfig,
        on_log: Callable[[str], None],
        on_state_change: Callable[[str, str], None],
        snapshot_fn: Callable[[], dict[str, object]] | None = None,
    ) -> None:
        self._pgid = pgid
        self._cfg = cfg
        self._on_log = on_log
        self._on_state_change = on_state_change
        self._snapshot_fn = snapshot_fn or (lambda: collect_snapshot(get_workspaces_dir()))
        self._stop_event = threading.Event()
        self._lock = threading.Lock()
        self._auto_paused_reason: str | None = None
        self._manual_paused = False
        self._thread: threading.Thread | None = None

    def start(self) -> None:
        if not self._cfg.enabled:
            return
        self._thread = threading.Thread(target=self._run, name=f"ram-watchdog-{self._pgid}", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop_event.set()
        if self._thread and self._thread.is_alive():
            self._thread.join(timeout=1.5)

    def manual_pause(self) -> bool:
        with self._lock:
            self._manual_paused = True
            return self._send_signal(signal.SIGSTOP, "Paused manually by user")

    def manual_resume(self) -> bool:
        with self._lock:
            self._manual_paused = False
            self._auto_paused_reason = None
            return self._send_signal(signal.SIGCONT, "Resumed manually by user")

    def evaluate_once(self) -> None:
        snap = self._snapshot_fn()
        mem = dict(snap.get("memory", {}))  # type: ignore[arg-type]
        thermals = dict(snap.get("thermals", {}))  # type: ignore[arg-type]
        psi = dict(snap.get("psi", {}))  # type: ignore[arg-type]
        psi_mem = dict(psi.get("memory", {}))  # type: ignore[arg-type]

        avail_mb = int(mem.get("mem_available_mb", 9999))
        swap_total_mb = int(mem.get("swap_total_mb", 0))
        swap_free_mb = int(mem.get("swap_free_mb", 0))
        soc_temp_c = float(thermals.get("soc_temp_c", 0.0))
        psi_full = float(psi_mem.get("full_avg10", 0.0))

        low_swap = (swap_total_mb == 0) or (swap_free_mb < self._cfg.min_swap_free_mb)
        mem_critical = (avail_mb < self._cfg.min_avail_ram_mb and low_swap) or (psi_full >= 45.0 and avail_mb < self._cfg.min_avail_ram_mb + 200)
        temp_critical = soc_temp_c > 0.0 and soc_temp_c >= self._cfg.thermal_pause_c

        with self._lock:
            if self._manual_paused:
                return

            if self._auto_paused_reason is None:
                if mem_critical:
                    reason = f"Low RAM/PSI guard (MemAvail={avail_mb}MB, SwapFree={swap_free_mb}MB, PSI_full={psi_full}%)"
                    if self._send_signal(signal.SIGSTOP, reason):
                        self._auto_paused_reason = "memory"
                        self._on_state_change("paused_ram", reason)
                elif temp_critical:
                    reason = f"Thermal guard (SoC={soc_temp_c:.1f}C >= {self._cfg.thermal_pause_c:.1f}C)"
                    if self._send_signal(signal.SIGSTOP, reason):
                        self._auto_paused_reason = "thermal"
                        self._on_state_change("paused_thermal", reason)
            else:
                mem_recovered = avail_mb >= (self._cfg.min_avail_ram_mb + 350) and psi_full < 25.0
                temp_recovered = soc_temp_c <= 0.0 or soc_temp_c <= self._cfg.thermal_resume_c
                if mem_recovered and temp_recovered:
                    reason = f"Resources recovered (MemAvail={avail_mb}MB, SoC={soc_temp_c:.1f}C)"
                    if self._send_signal(signal.SIGCONT, reason):
                        self._auto_paused_reason = None
                        self._on_state_change("running", reason)

    def _send_signal(self, sig: signal.Signals, reason: str) -> bool:
        try:
            os.killpg(self._pgid, sig)
            tag = "PAUSED" if sig == signal.SIGSTOP else "RESUMED"
            self._on_log(f"[RAM-GUARD] {tag} pgid={self._pgid}: {reason}")
            return True
        except ProcessLookupError:
            return False
        except OSError as exc:
            self._on_log(f"[RAM-GUARD] Signal {sig.name} failed: {exc}")
            return False

    def _run(self) -> None:
        while not self._stop_event.wait(self._cfg.poll_interval_sec):
            self.evaluate_once()
