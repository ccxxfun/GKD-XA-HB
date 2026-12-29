"""Static integration checks for the locally ported red-packet ledger."""

from pathlib import Path
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"


def read(relative: str) -> str:
    text = (ROOT / relative).read_text(encoding="utf-8")
    if "\ufffd" in text:
        raise AssertionError(f"Replacement character in {relative}")
    return text


def require(relative: str, *needles: str) -> None:
    text = read(relative)
    missing = [needle for needle in needles if needle not in text]
    if missing:
        raise AssertionError(f"Missing from {relative}: {missing}")


def main() -> None:
    kotlin_files = list((ROOT / "gkd-app/src/main").rglob("*.kt")) + list(
        (ROOT / "gkd-app/src/test").rglob("*.kt")
    )
    for path in kotlin_files:
        if "\ufffd" in path.read_text(encoding="utf-8"):
            raise AssertionError(f"Replacement character in {path.relative_to(ROOT)}")

    manifest = ET.parse(ROOT / "gkd-app/src/main/AndroidManifest.xml").getroot()
    receivers = manifest.find("application").findall("receiver")
    if not any(
        node.attrib.get(ANDROID + "name") == "li.gkd.app.ledger.LedgerDailyPushReceiver"
        for node in receivers
    ):
        raise AssertionError("Ledger daily push receiver is not registered")

    require(
        "gkd-app/src/main/kotlin/li/gkd/app/data/GkdAction.kt",
        'data object Ledger : ActionPerformer("ledger")',
        "                Ledger,",
    )
    require(
        "gkd-app/src/main/kotlin/li/gkd/app/ui/app/MainNavigation.kt",
        "entry<LedgerRoute>",
        "entry<LedgerSettingsRoute>",
        "entry<LedgerWeComSettingsRoute>",
    )
    require(
        "gkd-app/src/main/kotlin/li/gkd/app/data/backup/BackupManager.kt",
        "captureBackupEntries(includeLedgerRecords)",
        "withBackupRestore(prepared.ledgerConfig, prepared.ledgerRecords)",
        'readLedgerRecordsBackup(unzipDir.resolve("ledger_records.json"), restoreLedgerRecords)',
    )
    require(
        "gkd-app/src/test/kotlin/li/gkd/app/ledger/LedgerRuleTest.kt",
        "ledgerActionNameResolvesToRegisteredPerformer",
    )
    print(
        f"PASS: UTF-8 scan ({len(kotlin_files)} Kotlin files), manifest receiver, "
        "ledger action, routes, backup/restore hooks, action-registration regression hook"
    )


if __name__ == "__main__":
    main()
