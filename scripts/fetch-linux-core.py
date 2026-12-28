"""Compatibility entry point for the pinned Linux desktop binary."""
from pathlib import Path
import runpy
if __name__ == '__main__':
    runpy.run_path(str(Path(__file__).with_name('fetch-desktop-cores.py')))['download']('linux')
