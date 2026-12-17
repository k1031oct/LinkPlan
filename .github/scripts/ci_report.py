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


def summarize_junit_reports(report_dir: pathlib.Path) -> tuple[int, int, int, int, list[str], list[str]]:
    tests = failures = errors = skipped = 0
    failed_cases: list[str] = []
    suite_summaries: list[str] = []
    if not report_dir.exists():
        return tests, failures, errors, skipped, failed_cases, suite_summaries
    for xml_path in sorted(report_dir.glob("TEST-*.xml")):
        try:
            root = ET.parse(xml_path).getroot()
        except ET.ParseError:
            continue
        t = int(root.attrib.get("tests", 0))
        f = int(root.attrib.get("failures", 0))
        e = int(root.attrib.get("errors", 0))
        s = int(root.attrib.get("skipped", 0))
        tests += t
        failures += f
        errors += e
        skipped += s
        suite_name = root.attrib.get("name", xml_path.stem).rsplit(".", 1)[-1]
        suite_summaries.append(f"{suite_name}({t})")
        for tc in root.findall("testcase"):
            fail_node = tc.find("failure")
            if fail_node is None:
                fail_node = tc.find("error")
            if fail_node is not None:
                cls = tc.attrib.get("classname", "").rsplit(".", 1)[-1]
                name = tc.attrib.get("name", "")
                msg = (fail_node.attrib.get("message") or fail_node.text or "").strip()
                body_text = (fail_node.text or "").strip()
                app_lines = [line.strip() for line in body_text.splitlines() if "com.example." in line][:3]
                summary_parts = [line.strip() for line in msg.splitlines()[:2] if line.strip()] + app_lines
                failed_cases.append(f"{cls}.{name}: " + " | ".join(summary_parts)[:380])
    return tests, failures, errors, skipped, failed_cases, suite_summaries


def main() -> int:
    log_path = pathlib.Path(sys.argv[1])
    status = int(sys.argv[2])
    report_dir = pathlib.Path("app/build/test-results/testDebugUnitTest")
    tests, failures, errors, skipped, failed_cases, suite_summaries = summarize_junit_reports(report_dir)
    apk_dir = pathlib.Path("app/build/outputs/apk/debug")
    apks = [
        f"{p.name}({p.stat().st_size}B)"
        for p in sorted(apk_dir.glob("*.apk"))
    ] if apk_dir.exists() else []

    if status == 0:
        suites_str = ", ".join(suite_summaries) if suite_summaries else "none"
        summary = (
            f"CI PASS: tests={tests}, failures={failures}, errors={errors}, skipped={skipped}; "
            f"suites=[{suites_str}]; apks={apks}"
        )
        emit_command("notice", "Gradle CI Summary", summary)
        return 0

    text = log_path.read_text(errors="replace") if log_path.exists() else "(missing gradle log)"
    lines = text.splitlines()
    trigger_pattern = re.compile(
        r"(FAILED|FAILURE:|^(e:|w: .*(error|unresolved))|Execution failed|Error:|Caused by:|Unresolved reference|Exception:|Type mismatch|Argument type mismatch|No value passed|Could not |Manifest merger)"
    )
    skip_stack_pattern = re.compile(r"^\s*at (org\.gradle\.|java\.base/|jdk\.|sun\.|org\.codehaus\.)")

    captured: list[str] = []
    seen: set[int] = set()
    for idx, line in enumerate(lines):
        if trigger_pattern.search(line):
            for k in range(idx, min(len(lines), idx + 16)):
                if k in seen:
                    continue
                candidate = lines[k]
                if skip_stack_pattern.match(candidate):
                    continue
                seen.add(k)
                captured.append(candidate)

    parts: list[str] = []
    if tests > 0 or failed_cases:
        parts.append(f"JUnit tests={tests} failures={failures} errors={errors} skipped={skipped}")
        parts.extend(failed_cases[:25])
    if captured:
        parts.append("--- ERROR CONTEXT ---")
        parts.extend(captured[:180])
    else:
        parts.append("--- LOG TAIL ---")
        parts.extend(lines[-80:])

    combined = "\n".join(parts)
    chunk_size = 1800
    chunks = [combined[i : i + chunk_size] for i in range(0, min(len(combined), chunk_size * 8), chunk_size)]
    for idx, chunk in enumerate(chunks, 1):
        emit_command("error", f"Gradle CI Failure {idx}/{len(chunks)}", chunk)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
