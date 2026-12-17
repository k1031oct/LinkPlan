import pathlib
import re
import sys
import xml.etree.ElementTree as ET


def emit_command(kind: str, title: str, body: str) -> None:
    escaped = (
        body.replace("%", "%25")
        .replace("\r", "%0D")
        .replace("\n", "%0A")
    )
    print(f"::{kind} title={title}::{escaped}")


def summarize_junit_reports(report_dir: pathlib.Path) -> tuple[int, int, int, int, list[str]]:
    tests = failures = errors = skipped = 0
    failed_cases: list[str] = []
    if not report_dir.exists():
        return tests, failures, errors, skipped, failed_cases
    for xml_path in sorted(report_dir.glob("TEST-*.xml")):
        try:
            root = ET.parse(xml_path).getroot()
        except ET.ParseError:
            continue
        tests += int(root.attrib.get("tests", 0))
        failures += int(root.attrib.get("failures", 0))
        errors += int(root.attrib.get("errors", 0))
        skipped += int(root.attrib.get("skipped", 0))
        for tc in root.findall("testcase"):
            fail_node = tc.find("failure")
            if fail_node is None:
                fail_node = tc.find("error")
            if fail_node is not None:
                cls = tc.attrib.get("classname", "")
                name = tc.attrib.get("name", "")
                msg = (fail_node.attrib.get("message") or fail_node.text or "").strip()
                first_line = msg.splitlines()[0] if msg else ""
                failed_cases.append(f"{cls}.{name}: {first_line[:240]}")
    return tests, failures, errors, skipped, failed_cases


def main() -> int:
    log_path = pathlib.Path(sys.argv[1])
    status = int(sys.argv[2])
    report_dir = pathlib.Path("app/build/test-results/testDebugUnitTest")
    tests, failures, errors, skipped, failed_cases = summarize_junit_reports(report_dir)
    apk_dir = pathlib.Path("app/build/outputs/apk/debug")
    apks = [p.name for p in sorted(apk_dir.glob("*.apk"))] if apk_dir.exists() else []

    if status == 0:
        summary = (
            f"CI PASS: tests={tests}, failures={failures}, errors={errors}, skipped={skipped}; "
            f"apks={apks}"
        )
        emit_command("notice", "Gradle CI Summary", summary)
        return 0

    text = log_path.read_text(errors="replace") if log_path.exists() else "(missing gradle log)"
    lines = text.splitlines()
    pattern = re.compile(
        r"^(e:|w: .*(error|unresolved)|FAILURE:|Execution failed|Caused by:|> Task .* FAILED|> .*Error|.*Exception:|What went wrong:)"
    )
    matched: list[str] = []
    seen: set[str] = set()
    for line in lines:
        if pattern.search(line) or "FAILED" in line or "Unresolved reference" in line or "Could not " in line or "Type mismatch" in line or "Argument type mismatch" in line or "No value passed" in line:
            if line not in seen:
                seen.add(line)
                matched.append(line)

    parts: list[str] = []
    if tests > 0 or failed_cases:
        parts.append(f"JUnit tests={tests} failures={failures} errors={errors} skipped={skipped}")
        parts.extend(failed_cases[:20])
    if matched:
        parts.append("--- MATCHED ERRORS ---")
        parts.extend(matched[:100])
    parts.append("--- LOG TAIL ---")
    parts.extend(lines[-45:])

    combined = "\n".join(parts)
    chunk_size = 1800
    chunks = [combined[i : i + chunk_size] for i in range(0, min(len(combined), chunk_size * 8), chunk_size)]
    for idx, chunk in enumerate(chunks, 1):
        emit_command("error", f"Gradle CI Failure {idx}/{len(chunks)}", chunk)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
