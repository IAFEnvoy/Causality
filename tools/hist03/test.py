"""Compatibility entry point. Prefer ./gradlew regionalHistoryTest."""
import os
from pathlib import Path
import subprocess

if __name__ == '__main__':
    root = Path(__file__).resolve().parents[2]
    wrapper = root / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    raise SystemExit(subprocess.call([str(wrapper), 'regionalHistoryTest'], cwd=root))
