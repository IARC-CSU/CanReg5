*[← Previous: 1. What is CanReg?](01-what-is-canreg.md) · [Table of Contents](README.md) · [Next: 3. First Launch →](03-first-launch.md)*

---

# 2. Software Installation

## Install Java Runtime Environment (Java 8)

For **CanReg5 5.00.46**, install a recent **Java 8 Runtime Environment (JRE 8)** before running CanReg5 for the first time (for example, from Eclipse Adoptium Temurin, Azul Zulu, or Oracle Java).

## Download and Install CanReg5

Official CanReg5 releases are published on GitHub Releases:

- **Releases page:** <https://github.com/IARC-CSU/CanReg5/releases>

CanReg5 5.00.46 provides both standard **Windows installers** and cross-platform **portable ZIP archives**:

| Package | Platform | Contents |
| --- | --- | --- |
| `CanReg5-Setup.zip` | Windows | Standard Inno Setup installer (`CanReg5-Setup.exe`). Installs CanReg5 under Program Files (or per-user folder if running without admin rights), creates shortcuts, and supports in-place upgrades. |
| `CanReg5-with-R-Setup.zip` | Windows | Inno Setup installer that additionally bundles a standalone **R runtime** and **offline R packages** for generating tables and charts without internet access. |
| `CanReg5-Windows.zip` | Windows | Portable ZIP archive (`CanReg.jar`, `lib/`, `conf/`, `CanReg.exe`, `CanReg.bat`, PDF manual). |
| `CanReg5-Windows-with-R.zip` | Windows | Portable ZIP archive including the bundled R runtime and offline R packages. |
| `CanReg5-macOS.zip` | macOS | macOS App Bundle (`CanReg5.app`). |
| `CanReg5-Linux.zip` | Linux | Portable ZIP archive with `CanReg.sh` launcher. |
| `CanReg5-Instructions.pdf` | All | Standalone offline PDF copy of this handbook (also bundled inside distributions). |

### Installing from a Portable ZIP Archive

1. Download the ZIP archive for your operating system from GitHub Releases.
2. Extract the entire archive into a dedicated folder (for example on your Desktop or in your user folder), **preserving the internal directory structure**.
3. Launch CanReg5 using `CanReg.exe` / `CanReg.bat` (Windows), `CanReg5.app` (macOS), or `CanReg.sh` (Linux).

### Installing from a Windows Installer (`CanReg5-Setup.zip`)

1. Download and unzip `CanReg5-Setup.zip` (or `CanReg5-with-R-Setup.zip` for offline R support).
2. Run `CanReg5-Setup.exe` (or `CanReg5-with-R-Setup.exe`) and follow the setup wizard prompts.

## Recommended Third-Party Tools

### R and Offline R Packages

Advanced analytical features and Table Builder reports rely on **R**.

- On Windows, the **with-R** distributions (`CanReg5-with-R-Setup.zip` and `CanReg5-Windows-with-R.zip`) include both R and pre-downloaded offline R packages.
- Starting in CanReg5 5.00.46, bundled offline R packages (`.zip`) are **automatically installed** when missing into **R-version-isolated user library directories** (preventing collisions with older pre-R 4.0.0 packages). Stale pre-R 4.0.0 packages are automatically detected, purged from the CanReg5 user library, and excluded from `.libPaths()`.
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
