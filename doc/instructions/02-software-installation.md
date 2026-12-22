*[← Previous: 1. What is CanReg?](01-what-is-canreg.md) · [Table of Contents](README.md) · [Next: 3. First Launch →](03-first-launch.md)*

---

# 2. Software Installation

> **Experimental Alpha Notice (`5.00.47ALPHA`):** CanReg5 5.00.47ALPHA is an early preview release (earlier than Beta) that upgrades the platform to **Java 25 LTS** and **Apache Derby 10.17.1.0**. **Always test on a backup copy of your registry database** — database upgrades may not be backward-compatible with CanReg5 5.00.46 / Java 8.

## Do You Need to Install Java?

**It depends on which package you download:**

- **Installers (`CanReg5-Setup.zip`, `CanReg5-with-R-Setup.zip`, `CanReg5-macOS.dmg`):** **No separate Java installation is required.** Each installer embeds a slim, custom Java 25 runtime built with `jlink`, so CanReg5 runs completely self-contained on any supported 64-bit OS.
- **Portable ZIP distributions (`CanReg5-Windows.zip`, `CanReg5-Windows-with-R.zip`, `CanReg5-macOS.zip`, `CanReg5-Linux.zip`):** These are lightweight (~30–33 MB) app-only archives and **require a 64-bit Java 25+ Runtime Environment** installed on your system. (Launchers automatically prefer a local `./jre` folder if present, then fall back to system Java 25+.)

> **64-Bit OS Requirement:** Java 25 no longer supports 32-bit Windows. CanReg5 5.00.47ALPHA requires a 64-bit Windows, macOS, or Linux operating system.

## Download Packages Overview

Official releases are published on GitHub Releases: <https://github.com/IARC-CSU/CanReg5/releases>

| Package | Approx. Size | Platform | Java 25 Bundled? | R Bundled? | Notes |
| --- | --- | --- | --- | --- | --- |
| `CanReg5-Setup.zip` | ~70 MB | Windows (64-bit) | **Yes** (no separate install) | No | Inno Setup installer (`CanReg5-Setup.exe`) with custom `jlink` Java 25 runtime. |
| `CanReg5-with-R-Setup.zip` | ~260 MB | Windows (64-bit) | **Yes** (no separate install) | **Yes** | Inno Setup installer with Java 25 runtime, standalone R runtime, and offline R packages for zero-internet setups. |
| `CanReg5-macOS.dmg` | ~81 MB | macOS | **Yes** (no separate install) | No | Drag-and-drop disk image embedding a custom `jlink` Java 25 runtime inside `CanReg5.app`. |
| `CanReg5-Windows.zip` | ~30 MB | Windows (64-bit) | No (needs Java 25+) | No | Lightweight portable archive (`CanReg.jar`, `lib/`, `conf/`, 64-bit `CanReg.exe`, `CanReg.bat`, PDF manual). |
| `CanReg5-Windows-with-R.zip` | ~220 MB | Windows (64-bit) | No (needs Java 25+) | **Yes** | Portable Windows archive including standalone R runtime and offline R packages. |
| `CanReg5-macOS.zip` | ~33 MB | macOS | No (needs Java 25+) | No | Lightweight `CanReg5.app` bundle without bundled Java. |
| `CanReg5-Linux.zip` | ~30 MB | Linux (64-bit) | No (needs Java 25+) | No | Lightweight portable archive with `CanReg.sh` launcher. |
| `CanReg5-RestAPI-<version>.jar` | ~80 MB | Cross-platform | No (needs Java 25+ or Docker) | No | Standalone HTTP REST API server JAR for programmatic e-reporting (see Chapter 11). |
| `CanReg5-Instructions.pdf` | ~1 MB | All | — | — | Standalone offline PDF copy of this handbook (also bundled inside distributions). |

### Why Are the Installers Larger Than the Portable ZIPs?

The portable ZIPs contain only CanReg5 itself (~30–33 MB). The self-contained installers add:

- **+~40–48 MB** for the slim, custom `jlink` Java 25 runtime (16 required JDK modules with debug info stripped and zip-6 compression; `.dmg` is slightly larger than Windows Setup because Inno Setup uses heavier LZMA2 compression).
- **+~190 MB** in `CanReg5-with-R-Setup.zip` for the standalone Windows R runtime and pre-downloaded offline R package binaries.

### Installing from an Installer (Recommended)

- **Windows (`CanReg5-Setup.zip` or `CanReg5-with-R-Setup.zip`):** Unzip the download, run `CanReg5-Setup.exe` (or `CanReg5-with-R-Setup.exe`), and follow the wizard. Supports non-admin per-user installation fallback and in-place upgrades.
- **macOS (`CanReg5-macOS.dmg`):** Open the disk image and drag `CanReg5.app` into **Applications**.

### Installing from a Portable ZIP Archive

1. Ensure a **64-bit Java 25+** runtime (for example, Azul Zulu 25 or Eclipse Temurin 25) is installed.
2. Extract the entire ZIP archive into a dedicated folder, **preserving the internal directory structure**.
3. Launch using `CanReg.exe` / `CanReg.bat` (Windows), `CanReg5.app` (macOS), or `CanReg.sh` (Linux).

## Java 25 Platform Benefits

- **Automatic HiDPI Swing scaling** on modern high-resolution Windows and Linux displays.
- **UTF-8 default encoding across all operating systems**, eliminating Windows code-page corruption of accented or non-Latin patient names during CSV imports and exports.
- **Unlimited-strength AES encryption built in** — no separate JCE policy JAR downloads are needed for database encryption.
- **Native Apple Silicon (`arm64`) and macOS integration** (screen menu bar, Dock icon, `Cmd+,` Preferences, and safe `Cmd+Q` quit handling).
- **Upgraded core libraries:** Apache Derby 10.17.1.0, FlatLaf 3.5.4, Apache Batik 1.18, Jackson 2.18.3, JFreeChart 1.5.5, and updated Apache Commons libraries.

## Recommended Third-Party Tools

### R and Offline R Packages

Advanced analytical features and Table Builder reports rely on **R**.

- On Windows, the **with-R** distributions (`CanReg5-with-R-Setup.zip` and `CanReg5-Windows-with-R.zip`) include both R and pre-downloaded offline R packages.
- Bundled offline R packages (`.zip`) are **automatically installed** when missing into **R-version-isolated user library directories** (preventing collisions with older pre-R 4.0.0 packages). Stale pre-R 4.0.0 packages are automatically detected, purged from the CanReg5 user library, and excluded from `.libPaths()`.
- You can also run **Tools -> Install R packages** manually when offline package archives are present.

### PostScript / PDF Viewer

CanReg5 can export tables as PDF, DOCX, PPTX, HTML, and PostScript. For PostScript files on Windows, install Ghostscript and a compatible viewer if needed.

## Uninstalling CanReg5

To remove CanReg5 completely:

1. Back up any registry databases or exported data you want to keep.
2. Delete (or rename) the configuration and database folders in your user home directory:
   - `.CanRegClient`
   - `.CanRegServer`
   *(On Windows, press **Win + R**, enter `%UserProfile%`, and press OK. On macOS/Linux, these hidden folders are in `~/`.)*
3. Remove the application folder where CanReg5 was extracted or installed (or use Windows **Add or remove programs** for Inno Setup installations).

---

*[← Previous: 1. What is CanReg?](01-what-is-canreg.md) | [Table of Contents](README.md) | [Next: 3. First Launch →](03-first-launch.md)*
