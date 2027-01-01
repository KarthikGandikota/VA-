#!/usr/bin/env python3
"""Generate feature plan PDFs. Each file includes the implementation plan and test procedure."""

from pathlib import Path

from reportlab.lib.pagesizes import letter
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import inch
from reportlab.platypus import ListFlowable, ListItem, Paragraph, SimpleDocTemplate, Spacer

OUT = Path(__file__).resolve().parent

PLANS = [
    {
        "file": "01-agent-foundation.pdf",
        "title": "Agent foundation",
        "plan": [
            "Keep the existing AgentRuntime, ToolRegistry, and planner.",
            "Add canonical tool names and keep open_application / close_application as aliases.",
            "Add READY, WAITING_FOR_USER, and CANCELLED states with legal transitions.",
            "Validate every call, apply safety policy, redact secrets, and enforce timeouts.",
            "Stop repeated identical actions and cancel from the chat Stop control.",
        ],
        "tests": [
            "Run ./gradlew :app:testDebugUnitTest.",
            "Confirm ToolRegistryTest sees launch_app and the legacy aliases.",
            "Confirm TaskStateTest allows PLANNING to READY and EXECUTING to CANCELLED.",
            "On a phone, start a task and press Stop. The task must finish as CANCELLED.",
        ],
        "result": "JVM tests passed in this environment. Device cancellation was not run because no phone was attached.",
    },
    {
        "file": "02-android-automation.pdf",
        "title": "Android device automation",
        "plan": [
            "Keep AccessibilityService as the on-device backend.",
            "Add long press, double tap, clear text, IME enter, and current activity.",
            "Reject coordinates outside the current screen.",
            "Add a host ADB CLI for USB and wireless devices, screenshots, UIAutomator dumps, launch, tap, swipe, and type.",
            "Keep DeviceDriver as the seam for a future iOS driver.",
        ],
        "tests": [
            "cli/va devices with platform-tools installed.",
            "With a phone: cli/va device-info, cli/va launch com.android.settings, cli/va ui-tree.",
            "On device with Accessibility enabled: Open Settings, tap a visible row, type, press back.",
            "Confirm a missing adb binary returns a non-zero CLI error.",
        ],
        "result": "CLI listed zero devices and failed closed when adb was removed from PATH. Live taps were not run.",
    },
    {
        "file": "03-screen-perception.pdf",
        "title": "Screen perception",
        "plan": [
            "Normalize accessibility and UIAutomator observations into UiNode.",
            "Rank selectors by view id, description, and text.",
            "Classify dialogs, loading, search, forms, and lists from observed nodes.",
            "Diff screens after actions.",
            "Run ML Kit OCR on screenshots and ground targets only inside the current screen.",
        ],
        "tests": [
            "Run PerceptionTest.",
            "On device, open Settings and refresh the inspector tree.",
            "Confirm labels match the visible screen and OCR lines match screenshot text.",
        ],
        "result": "PerceptionTest passed (5 tests). OCR and live trees were not captured from a phone here.",
    },
    {
        "file": "04-closed-loop.pdf",
        "title": "Closed-loop execution",
        "plan": [
            "Observe, plan, validate, act, verify, recover, replan.",
            "Classify failures such as missing elements, timeouts, and permission errors.",
            "Recover by re-reading the tree, dismissing a dialog, or relaunching after a crash.",
            "Do not mark a search complete until text was typed and submitted.",
        ],
        "tests": [
            "Run RuntimeSupportTest for loop detection and failure classification.",
            "On device, request a missing control and confirm VA re-observes instead of reporting success.",
            "Open YouTube, search, and confirm the query was submitted.",
        ],
        "result": "Classification and loop tests passed. Recovery on a live app was not observed here.",
    },
    {
        "file": "05-memory.pdf",
        "title": "Persistent memory",
        "plan": [
            "Store conversations, tasks, execution history, preferences, and skills in Room.",
            "Redact secrets before persistence.",
            "Let the user delete local memory from the inspector.",
            "Do not store passwords or authentication tokens in ordinary memory.",
        ],
        "tests": [
            "Build the app so Room/KSP generates DAOs.",
            "On device, run a task, reopen VA, and confirm task history remains.",
            "Use Delete local memory and confirm history is gone.",
        ],
        "result": "Room compiled into the debug APK. Persistence was not exercised on a device.",
    },
    {
        "file": "06-mcp.pdf",
        "title": "MCP and external agents",
        "plan": [
            "Use @modelcontextprotocol/sdk 1.32.3 with stdio and registerTool.",
            "Expose device tools without requiring VA's LLM.",
            "Keep the Android control API on localhost with a bearer token.",
            "Document adb forward for the on-device API.",
        ],
        "tests": [
            "Start the MCP server and list tools with the official client.",
            "Call get_devices and confirm the result matches adb devices.",
            "On device, call the local API without a token and expect 401.",
        ],
        "result": "Stdio handshake listed 11 tools and get_devices returned an empty list. Token rejection was not run on a phone.",
    },
    {
        "file": "07-skills.pdf",
        "title": "Skills and workflows",
        "plan": [
            "Register Settings, Browser, Camera, Files, Maps, Calendar, Contacts, and YouTube skills.",
            "Each skill lists tools, preconditions, workflow, recovery, and tests.",
            "Execute skills through the same agent runtime and live observation.",
            "Do not auto-replay sensitive workflows without authorization.",
        ],
        "tests": [
            "RuntimeSupportTest validates all eight skills against the tool registry.",
            "On device, run the YouTube and Settings demos and confirm observation-based taps.",
        ],
        "result": "Skill validation passed on the JVM. Demo workflows were not run on hardware.",
    },
    {
        "file": "08-dashboard.pdf",
        "title": "Developer dashboard",
        "plan": [
            "Keep debugging off the main chat surface.",
            "Add an Inspect screen for device info, UI tree, task state, failures, local server, and memory deletion.",
            "Show the control token only on that inspector.",
        ],
        "tests": [
            "Install the APK, open Inspect, and refresh observation.",
            "Confirm chat remains usable after returning from the inspector.",
            "Start the local server and confirm a token is shown.",
        ],
        "result": "Dashboard composable compiles into the APK. UI interaction was not run on a device or emulator.",
    },
    {
        "file": "09-cli-sdk.pdf",
        "title": "CLI and SDKs",
        "plan": [
            "Implement cli/va as a thin wrapper over va_cli.py.",
            "Python and TypeScript SDKs call the same CLI.",
            "Return structured JSON and fail closed on ADB errors.",
        ],
        "tests": [
            "cli/va devices",
            "Import VaClient in Python and JavaScript and list devices.",
            "With a phone, launch Settings through the SDK and confirm the UI tree package.",
        ],
        "result": "Python and TypeScript clients listed zero devices. Hardware launch was not tested.",
    },
    {
        "file": "10-models-multidevice.pdf",
        "title": "Models, multi-device, and iOS seam",
        "plan": [
            "Keep local GGUF inference as the default.",
            "Add optional OpenAI-compatible and Ollama providers behind LlmProvider.",
            "Route by availability, preferring local models.",
            "CLI selects a device with --serial when several phones are connected.",
            "Document that iOS needs WebDriverAgent; do not pretend Accessibility works there.",
        ],
        "tests": [
            "Confirm chat still requires a loaded GGUF.",
            "Confirm agent heuristics can run without a model.",
            "Connect two devices and pass --serial.",
            "Call the iOS driver and expect an explicit unsupported error.",
        ],
        "result": "Provider and driver code compiles. Multi-device and iOS runs were not available.",
    },
]


def build(plan: dict) -> None:
    styles = getSampleStyleSheet()
    title = ParagraphStyle("PlanTitle", parent=styles["Title"], fontSize=18, spaceAfter=12)
    heading = ParagraphStyle("PlanHeading", parent=styles["Heading2"], fontSize=13, spaceBefore=10, spaceAfter=6)
    body = ParagraphStyle("PlanBody", parent=styles["BodyText"], fontSize=10, leading=14)
    doc = SimpleDocTemplate(
        str(OUT / plan["file"]),
        pagesize=letter,
        leftMargin=0.8 * inch,
        rightMargin=0.8 * inch,
        topMargin=0.8 * inch,
        bottomMargin=0.8 * inch,
        title=plan["title"],
    )
    story = [
        Paragraph(plan["title"], title),
        Paragraph("VA Autonomous Mobile AI Agent Platform", body),
        Spacer(1, 8),
        Paragraph("Implementation plan", heading),
        ListFlowable(
            [ListItem(Paragraph(item, body)) for item in plan["plan"]],
            bulletType="1",
        ),
        Paragraph("How to test", heading),
        ListFlowable(
            [ListItem(Paragraph(item, body)) for item in plan["tests"]],
            bulletType="1",
        ),
        Paragraph("Result from this implementation pass", heading),
        Paragraph(plan["result"], body),
        Spacer(1, 10),
        Paragraph(
            "Status labels: implemented and tested means a command in this repository was run and passed. "
            "Device behavior is implemented but not tested until a phone run is recorded.",
            body,
        ),
    ]
    doc.build(story)


def main() -> None:
    for plan in PLANS:
        build(plan)
        print(plan["file"])


if __name__ == "__main__":
    main()
