"""Copy only project sources to a short ASCII Windows temp build view."""

from pathlib import Path
import os
import shutil


SOURCE = Path(__file__).resolve().parents[1]
DEST = Path(os.environ["TEMP"]) / "gkd-build-view"
MODULES = ("gkd-aidl", "gkd-app", "gkd-db", "gkd-hidden-api", "gkd-priv-ui",
           "gkd-selector", "buildSrc", "gradle", "version", ".github")
FILES = ("settings.gradle.kts", "build.gradle.kts", "gradle.properties", "gradlew",
         "gradlew.bat", "stability_config.conf", "package.json", "pnpm-lock.yaml",
         "pnpm-workspace.yaml", "LICENSE", "README.md", "CHANGELOG.md")
SKIP = {"build", ".gradle", ".kotlin", ".git", ".local-build-tools"}


def ignore(directory: str, names: list[str]) -> set[str]:
    return {name for name in names if name in SKIP or name.endswith((".pyc",))}


def main() -> None:
    DEST.mkdir(parents=True, exist_ok=True)
    for module in MODULES:
        shutil.copytree(SOURCE / module, DEST / module,
                        ignore=ignore, ignore_dangling_symlinks=True, dirs_exist_ok=True)
    for name in FILES:
        shutil.copyfile(SOURCE / name, DEST / name)
    print(DEST)


if __name__ == "__main__":
    main()
