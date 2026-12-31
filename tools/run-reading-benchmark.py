"""Run the two separately installed Android reading benchmark APKs."""
import argparse
from pathlib import Path
import subprocess


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("serial")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--no-install", action="store_true")
    parser.add_argument("--order", nargs="+", choices=("dictionary", "model"),
                        default=["dictionary", "model", "model", "dictionary"])
    parser.add_argument("--start-at", type=int, default=1)
    args = parser.parse_args()
    adb = [args.adb, "-s", args.serial]
    apks = Path("build/outputs/reading-bench")
    keys = ("dictionary", "model")
    if not args.no_install:
        for key in keys:
            subprocess.run([*adb, "install", "-r", str(apks / f"{key}.apk")], check=True)
    for run, key in enumerate(args.order, start=args.start_at):
        package = f"jp.tenari.flick.readingbench.{key}"
        subprocess.run([*adb, "shell", "am", "force-stop", package], check=True)
        print(f"Run {run}: {key}", flush=True)
        result = subprocess.run([*adb, "shell", "am", "instrument", "-w", "-r",
                                 f"{package}/jp.tenari.flick.ReadingBenchmark"],
                                capture_output=True, check=True, timeout=900)
        (apks / f"pixel-{run}-{key}.txt").write_bytes(result.stdout)
        report = result.stdout.decode("utf-8")
        for line in report.splitlines():
            if line.startswith(("variant=", "counts=", "hits_", "false_positive=", "all_", "pss_")):
                print(line, flush=True)
        if "INSTRUMENTATION_CODE: -1" not in report or "hits_surface=" not in report:
            raise RuntimeError(report)


if __name__ == "__main__":
    main()
