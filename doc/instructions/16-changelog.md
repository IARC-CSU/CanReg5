*[← Previous: 15. About & Acknowledgments](15-about.md) · [Table of Contents](README.md)*

---

# 16. Changelog

The complete version history for CanReg5 is maintained in [`changelog.txt`](../../changelog.txt) and can also be viewed as [HTML](../../changelog.html).

```text
# CanReg5 Changelog

## 5.00.47ALPHA
- Integrate CanReg5 REST API into the monorepo (`rest-api/`) with automated Maven artifact publishing to GitHub Packages and standalone REST API JAR release assets
- Add append-only `APP.AUDIT_LOG` table with lazy schema auto-migration and enforce `UserRightLevels.API` desktop login isolation
- Harden REST API security: remove main-DB clinical `GET` endpoints, enforce owner-only UUID bulk worker status/report access, restrict population writes to `SUPERVISOR`, prevent path traversal and upload retention, enforce constant-time SHA-256 auth and per-IP rate limiting, sanitize error responses and logs, and expand audit logging (including failed auth and bulk events)
- Add `REJECT`, `UPDATE`, and `OVERWRITE` bulk import modes alongside `CREATE_ONLY`, fix async bulk worker persistence bugs, and add max-row / concurrency guards
- Add Supervisor localhost-only REST API controls under Management -> Advanced (Start REST API, Stop REST API, Open REST API Docs / Swagger UI), launching the optional standalone REST API JAR bound strictly to 127.0.0.1 with automatic cleanup on logout/exit
- Add headless Linux server support: CanRegServer.sh wrapper, ServerLauncher CLI flags (--registry, --host, --port, --start-db-server, --db-password-file) with SIGTERM shutdown hook, encrypted DB boot-password resolution via CANREG_DB_PASSWORD_FILE, headless client delegation, and sample systemd unit templates in helpers/linux/
- Upgrade CanReg5 platform to Java 25 LTS with self-contained jlink runtime bundling for Windows (64-bit Inno Setup launcher) and macOS (.dmg installer)
- Upgrade core dependencies: Apache Derby 10.17.1.0, FlatLaf 3.5.4, Apache Batik 1.18, Jackson 2.18.3, JFreeChart 1.5.5, and Apache Commons libraries
- Modernize Look & Feel options with FlatLaf themes and improved macOS desktop/menu-bar integration
- Add experimental Fellegi-Sunter probabilistic record linkage engine with unsupervised EM parameter estimation, Jaro-Winkler / phonetic / date comparators, multi-pass SQL blocking, standard-variable cold-start priors, and EM Parameters UI tab
- Fix Fellegi-Sunter EM training running away with the default blocking passes (first name lost its weight, nearly every candidate pair counted as a match, and birth date was never estimated): EM now uses a global prior lambda over the candidate pairs of the search and default passes, estimates every variable, weighs exact agreement with term frequencies, and ignores sex agreement when the first name agrees; training keeps the configured prior lambda and thresholds
- Add a default Fellegi-Sunter blocking pass without the birth date (sex, phonetic surname, first-name prefix) so duplicates with a missing or mistyped birth date are found
- Support ALPHA experimental prerelease channel with warning banners in GitHub Releases and downloads page

## 5.00.46BETA
- Fix morphological families of ICD-O-3.2 codes in MorphFam.txt
- Add prominent local-only browser privacy disclaimer to Cancer Registry Completeness Analyzer
- Support wide tumour-level CSV exports with numbered source columns in Cancer Registry Completeness Analyzer
- Fix wide source export headers, hidden TumourID column lookup, Derby ResultSet lifecycle (XCL16), and unknown CompareAlgorithms fallback
- Adjust Age vs Birth Date vs Incidence Date quality check so that a 1-year difference produces a Query (warning) rather than an Invalid (error) status across all registry modules and ad-hoc analysis
- Suppress holding database controls ("Move Into Main DB", "Delete Holding DB", "Select All Records") and Max Lines box in Ad-hoc mode
- Ensure all table progress bars (Patients, Tumours, Sources) and Overall progress end at 100% upon import completion even if table(s) are skipped
- Support single-file flat tumour imports in ad-hoc analysis and file importer: add "Use file for all tables" button, automatic single-file detection, prompt when only one file is selected, and link tumours to patients via line number and TumourID when PatientRecordID is unmapped
- Persist learned manual variable mappings across import sessions with table-aware foreign-key mapping
- Set Record Status (RecS) to 1 by default on import when missing, and update based on check outcome when Do Checks is selected (errors change to 0, warnings keep 1)
- Fix duplicate key collisions in TUMOUR table during ad-hoc import by ensuring uniqueness of generated TumourID, preserving mapped PatientRecordID, syncing tumour foreign keys, and expanding import cache capacity
- Converted user instructions and handbook into GitHub-Flavored Markdown in doc/instructions/ with offline image bundling and chapter navigation
- Added Cancer Registry Completeness Analyzer tool to Tools menu with full offline D3/Tailwind bundling and step-by-step export guidance
- Migrate version check, release download, and instructions PDF links from legacy IACR URLs to GitHub
- Non-blocking background update checks in Options dialog with semantic version comparison
- Dynamic changelog viewer migrated to GitHub with automatic local fallback when offline
- Automated compilation and bundling of CanReg5 Instructions PDF across all release distributions with fallback download support
- Fix cross-platform template directory resolution in R report generation on macOS and Linux
- Isolate CanReg5 R user library directories by R major/minor version to prevent pre-R 4.0.0 package collisions
- Automatically install bundled offline R packages (.zip) into user library when missing
- Automatically detect and purge stale pre-R 4.0.0 packages from user library and exclude incompatible libraries from .libPaths()
- Fix runtime library Class-Path in CanReg.jar manifest
- Fix duplicate record creation and ensure proper deletion of holding records when importing updates to production
- Improve holding database promotion performance with batch transactions, statement caching, and background progress dialog
- Automated installer packaging for Windows, macOS, and Linux
- GitHub Actions CI/CD release pipeline with automated R package bundling
- Headless unit testing suite across core modules
- Cleaned and consolidated dependency libraries in lib/
- Cross-platform Table Builder progress reporting for R scripts (macOS, Linux, and Windows)
- Non-blocking background task execution for Table Builder to prevent GUI freezing
- Fix crash in Childhood Cancer (ICCC) table generation when data contains only a single sex or missing childhood age groups
- Fix syntax parse error in PowerPoint slide deck generator and R table builder scripts
- Update Table Builder to version 1.15
- Fix patient deduplication blocking, date/number similarity scoring, and duplicate symmetric result pairs
- Fix chronological date handling in age calculation

## 5.00.45
- Holding database
- Ad-hoc analysis
- Improved person search perfomance
- Memory leak fixes

## 5.00.44m
- Updated the CI5 comparison data to the latest volume (XII)

## 5.00.44k 
- Updated the Spanish translations of the standard reports.
- Fixed bug in translated field in report.

## 5.00.44j
- Updated the Spanish translations of the standard reports.

## 5.00.44i
- Updated texts in standard reports.
- Updated libraries.

## 5.00.44h
- New Features: save list of person search matches as spreadsheet.
- Fixed link to latest version information.
- Table builder:
  - Add version 1.01 to use automatic update.
  - Fix table age specific rate by site.
  - Files renamed.
  - Bundled R updated to 4.0.5.
  - R packages updated.
- Other minor fixes.

## 5.00.44g
- Table builder:
  - Better progress bar when installing bundled R packages.
  - Fixed bug where installing bundled R packages never finished.
  - Table builder scripts can be updated independently of CanReg.
  - Updated list of R packages needed.

## 5.00.44f
- CanReg can now be bundled with an installation of R and packages that are known to work. (Windows only.)

## 5.00.44e
- Table builder is now compatible with latest version of R (4.0.3) libraries. 

## 5.00.44d
- Fixed a bug related to answering 'no' to 'really close?' for record with changes.

## 5.00.44c
- Fixed a bug in recording of unknown dates.

## 5.00.44b
- Table builder is now compatible with latest version of R. (4.0.0)
- Population data sets with different reference populations are not compatible.
- Added Ruby script to recode variables in a CSV file.
- Added help files to scripts.

## 5.00.44
- Table Builder:
  - Data visualizations in R are now translated to Russian, Spanish and Portuguese.
    - As usual, defaults to English if no language is available.
  - Web browser based interactive analysis ("Shiny builder") is now out of its BETA phase.
  - Update to CI5XI for comparison.
  - Progress bar added for launching R/installing packages on Windows systems.
  - Fixed a bug with "total population" being unisex.
  - ICCC table added to report.
  - Import/export system.
  - Digit rounding fix.
  - Harmonization of labels in conf files.
  - Population datasets are now sorted by name in Table Builder.
  - Updated list of R packages needed.
- Memory leaks fixed. (With Betty Carballo and Patricio Carranza.)
    - Remote sessions are automatically logged out if connection drops.
- Warning message when trying to add duplicate short names of variables -- also across tables.
- Fixed a bug where existing source records could disappear during import.
- Added a very simple ADHOC database XML for data analysis/quality control.
- Added database variable name in the variables association panel.
- Fixed a possible user interface freeze if entering incorrect dates.
- Basic support for non-Gregorian dates added.
- Rcan updated to 1.3.71
- Added a jRuby script to generate ICCC and ICD10 based on ICD-O-3 without launching CanReg5.
- Added a Ruby script to split source records to facilitate migration from flat databases to CanReg5.
- jcalendar updated
- Various fixes.

## 5.00.43b
- Updated the install_packages script.
- Language codes sent to R scripts.
- Various fixes.

## 5.00.43
- Analysis features updated in collaboration with Mathieu Laversanne:
  - Replaced ReportR with Officer for generating docx and pptx documents. (This should take care of troubles related to the different architecture of R/Java.)
  - Web based data analysis functionality added using the Shiny R library. (This functionality is still at a BETA stage.)
  - Fixed various data visualizations (pies, ...)
  - Fixed CI5 and DQ table
  - Empty values accepted in analytical files.
  - Male breast cancer into account in rapport generator/other visualizations.
  - Rcan updated.
- Fixed bug in file copy during restore from backup for some users with non-Latin character sets.
- Fixed bug with headless splash screen.
- Import now works for databases that do not collect ICCC.
- Simple (one level) dictionaries can now allow varying code lengths.
- When encrypting your database you can specify the length of the key and algorithm (AES/DES) used for improved security. 
- Population dataset batch import/export added.
- RMI now uses a fixed port for communication.
- Other fixes.

## 5.00.42
- Analysis features updated in collaboration with Mathieu Laversanne:
  - Default report for further editing in Word or similar added.
    - Template system implemented.
  - Default slide deck for further editing in Power Point or similar added.
  - Updated and harmonized look of most data visualizations.
  - New visualizations added.
  - Log files for analysis improved.
  - Changed all .R references in CanReg code and conf files to .r. (This improves Linux/Mac compatibility.) 
- Updated the R package installer 
  - Created an installer that comes with bundled R packages for the latest version of R (Currently 3.4.2).
  - R packages that CanReg5 uses are installed in a separate folder among the user's R libs so that we have more control over packages we use.
  - R script to clean the folder for R packages added.
- ICD-O-3 1st revision is now implemented in the checks and conversions by translating and adapting Jacques Ferlay's C++-code and tables.
  - New codes are added to the dictionaries when setting up a new CanReg5 system. Existing users must add the codes manually if desired. 
  - Added a default dictionary of morphological codes on 5 characters.
  - Default labels harmonized with http://codes.iarc.fr .
- Improved messages from Topography and Morphology checks.
- Big parts of importing/exporting rewritten using an updated Java CSV library.
- Users can save and load population datasets to and from (JSON) files.
- SEER stat integration improved.
  - CanReg specific DD file compatibility. (Requires SEER*prep from August 2017 or newer.)
  - Vital Status and Grade (if collected and configured in CanReg XML) properly exported
- Users can choose English/Short/Standard labels instead of the full variable names as labels for data entry forms, as well as in the variable chooser (Export/frequencies etc.).
- Fixed a bug in the list of defined servers during login that occurred sometimes when users had more than a certain number defined.
- Files generated (either by exporting or saving tables in frequencies by year) now open in the associated software automatically.
- Fixed off by one error when counting cases to be imported.
- Fix bug where ICCC codes were not generated during import.
- Updates to the Russian translation by Anton Ryzhov.
- Some updates to the French translation by Eric Masuyer.
- Java Runtime Environment (JRE) 8 is now required.
- Stability improvements.
- Other fixes.

## 5.00.41b
- Fixed bug in generation of variables list if source table contains more fields than patient table.

## 5.00.41
- New data entry form. (Developed in collaboration with Betty Carballo and Patricio Carranza.)
- Ability to enable/disble new data entry form in Options.
- Removed latest news since Twitter no longer allows access to their API as RSS.
- Improved layout for login and welcome screens for big fonts.
- Updated Spanish translation.
- Updated JavaDB to version 10.13.1.1.
- Small fixes.

## 5.00.40
- Date format for data entry can now be chosen at user level. (Under "Options".)
- Added detection of uninstallation/reinstallation/updates of R/GS software.
- Improved year selection in table builder.
- Updated R libraries and R script for installation of those.
- Character separated file extension now defaults to CSV even for tab separated files.
- Added another common population format for children ([0,5>,[5,10>,[10,15>).
- Fixed a bug in that hindered user setting number of cancers in top N cancer trends. (R tables configuration files.)
- Updated Spanish translation.
- Various fixes.

## 5.00.39
- Users can now perform "Exact search" while entering a new case.
- System definition files are now always saved in UTF-8.
- [ModifuDatabaseStructureInternalFrame] Save button now disabled while saving a file.
- Slight restructure of the main menus to make them more consistent.
  - Options are now always visible - even when not logged in.
  - Migrate from CR4 is a separate sub-menu under Tools.
  - Import under data entry always wants data in CR5 format, the CR4 import function is under Tools->Migrate from CR4.
- Enter now skips to next field during data entry.
- Fixed a bug in the filter wizard where it would not pick up the change of table when changing to a join of all three tables.
- Fixed a bug where the date was sometimes not saved if it was unparsable.
- Frequencies by year now does not allow selection of patients or sources alone.
- Range and filters now work again when selecting only Tumour table in frequencies by year.
- Fixed a bug where pie-charts and bar-charts would not be generated if any cases were recorded with unknown sex codes.
- Versioning system changed from Mercurial to Git.
- Better handling of Unicode characters in output files.
- Other improvements.

## 5.00.38
- Improved handling of non-standard database filenames.
- Improved error messages.
- Escaped character in export file header
- Other bugfixes.

## 5.00.37
- Fixed a bug in the Date of Last contact check introduced in the previous version.
- Fixed a bug where updates to Source records were sometimes not imported.
- Other minor fixes.

## 5.00.36
- Fixed a bug occurring in some tables if the decimal point was not '.' (ie. Russian locale.)
- Saving frequency tables now also produces pivot tables.
- Hid "Other" age group structure button.
- Unknown age code is now dynamic.
- DLC check now with improved handling of unknown dates.
- Allow a lenience for a date being prior to another date in the case of unknown dates.
- DateHelper function "years between" two dates now takes better into account unknown dates.
- Other minor fixes.

## 5.00.35
- Fixed a bug in the import of datasets split in three tables where sometimes not all cases were imported.

## 5.00.34
- Fixed (Temporarily) the Age-Specific Time Trends script. (It now computes rates/trends for age groups >=40 and for all sites together only)
- Fixed a bug where some non-Latin characters were not exported correctly, but showed up as question-marks. Now properly implemented as unicode (UTF-8).
- Fixed a bug related to import of patients with multiple tumours.
- Turkish translation updated.
- Other minor fixes.

## 5.00.33
- Corrected the Age Specific Rates script (was generating fake values, used for graphs, when exporting as CSV)
- Removes the double extension from output files if HTML is selected (e.g. test.html.html)
- Added SVG saving option to the Top Cancers Barchart script
- Improved Population Pyramid script
- Added some more default age group structures. (Cut off at 70 and 60.)
- Added Beta Version of Time Trends (Age Specific) + Other functions
- Temporarily removed values in barchart (bug)
- Other minor fixes

## 5.00.32
- Time trends added. 
- CI5editorial tables added as an analysis option.
- AgeSpecificRatesTopX table now sorts cancers by ASR.
- Poplation pyramid improved.
- ASR Top Cancers bar chart added.
- Fixed a bug where ASR was by 1.000.000 instead of 100.000 in the charts of top 10 cancers.
- Fixed a bug where R would not be called in the background on Linux/OSX.
- Improved the handling of obsolete cases in analysis.
- Improved the handling of pending/deleted/duplicate cases in analysis.
- All sites but skin added to quality indicators.
- Added truncation by age groups.
- Changed the way external programs are called. (Now calling with an array of strings instead of calling with just a string.) This solves problems on Mac and Linux, and improves security on Windows.
- Other updates to the R scripts/analytical functions.
- Updated the code for barcharts and piecharts to take into account upcoming changes to ggplot.
- Russian translation updated.
- Other minor fixes.

## 5.00.31
- Age specific rates for top X cancer sites figure added (SA).
- Data Quality table added (SA).
- Updated other R scripts.
- Added functionality to distribute R packages for CanReg5.
- Table Header and Table Label now passed as arguments to the R scripts.
- Improved detection of lines in output from R.
- R now only installs needed dependencies - not recommended ones.
- Exportizer path added to options.
- Other minor fixes.

## 5.00.30
- Fixed a bug where some times a record would be locked and inaccessible after creating a new record specifying the ID.
- Cleaned some code.
- Other minor fixes.

## 5.00.29
- Improved handling of patients missing tumour records.
- Improved functionality for user created table definitions and R scripts.
- Improved readability of some text on screen.
- Other minor fixes.

## 5.00.28
- Improved handling of separating characters within strings while exporting data.
- Reference population now displayed on Age Specific Rates per 100.000 table.
- Added a new age group structure.
- Changed an inconsistency in the way that age group structures were displayed.
- Other minor fixes.

## 5.00.27
- The latest Java update (7u21 and 6u45) broke CanReg5 integration of R and GS due to a new restriction in spaces in file names. This is a quick work around that solves the problem on Windows machines, in most languages (including Spanish, Portuguese, and English).
- Fixed a bug in the testScript.r where generate SVG or PNG did not work.

## 5.00.26
- CanRegDAO should now be more thread safe.
- Improved the connection to SEER*stat.
- Updated some R scripts.
- When restoring from backup, CanReg5 now always renames existing folders and files instead of overwriting them.
- Added Lastcontact and Vital Status to the SEERprep.conf file.
- Handbook: Updated to a more compact book layout.
- Handbook: Fixed some lines/graphics that went into the margins.
- "Latest news" now working again. (The down time was due to a change in Twitters API.)
- Other minor fixes.

## 5.00.25
- R script generated by CanReg5 now functions like the R scripts in the script folder by cat'ing out the file names generated. CanReg then reads from a report file instead of STOUT to decide on files generated by R.
- Improved the "makeSureGgplot2IsInstalled.R" script by changing the repo to a dynamic one and the installation of packages to local folder more explicit.
- Made the export window more dynamic.
- Fixed a bug in the range filter panel occuring when the list of previous filters was missing.
- Started migrating away from the Swing Application Framework.
- Updated many libraries.
- Other fixes.

## 5.00.24
- Fixed an error in ggplot pie charts occuring if any category had a 0 count.
- Updated: The latest ggplot2 no longer allows options(title=""), but needs labs(title="").
- Improved error handling in the population dataset editor.
- Modify Database Structure: Short name of new variables no longer default to "Default name" and there is now a check to see if they are empty before saving.
- Fixed a bug occuring when selecting no standard variable.
- Turkish translation partially done.
- Other fixes

## 5.00.23
- Fixed bug occuring when top or morph did not have the appropriate length in the ICD03 to 10 module.
- Fixed a bug in the import function where the character set of the imported files were sometimes not taken into consideration.
- Fixed a bug in the person search where weights of the links were not taken into account.
- Fixed a bug occurring when a short name of a variable was a registered word.
- Other bug fixes.

## 5.00.22
- Fixed a bug where the browser didn't work without a filter/range. (Added too many parentheses in last update.)
- New tables added. Previews updated.
- "Top10" and "Cases by age group" charts can now be generated using R (with ggplot).
- Generators for R and JChart implemented plus helper functions.
- A builder for R files added.
- "makeSureGgplot2IsInstalled" script added.
- Added some static paths to the globals.
- Added chart-type, file-type, count-type, and sex-labels to table builder interface.
- Other bug fixes.

## 5.00.21
- Cases by age group Pie and Bar charts added.
- Top 10 cancer sites can now also be represented as bar a chart.
- Added a write to PDF function to the built in canreg5 chart viewer.
- PDSEditor: "Save as new" button added as suggested by Max Parkin. 
- If user enter name of PDS in standard format (Name, Year), the date is automatically filled/suggested.
- Removed the rates from the Cases table.
- Legends are now optional in charts - and definable in the .conf file associated with the table.
- The user can now copy the data behind the charts in the chartviewer to clipboard, ready to be pasted into general spread sheets, ie excel.
- Charts can now directly be written as csv files.
- Added some parentheses to account for ORs in filters.
- Fixed a bug in the top 10 cancers tables where sites with the same numbers of cases led to dropped data.
- AgeSpecificCases tables no longer counts all D's into Others & Unspecified.
- Upgraded JFreeChart to 1.00.14 and JCommons to 1.00.17.
- Upgraded OpenCSV to version 2.3.
- Improved the colours of the top N Bar Chart.
- Updated the top10bar preview image.
- Updated the counting and grouping algorithm of ICD10 codes.
- Internationalized some strings.

## 5.00.20
- The display now refreshes after removing a variable in the tool to edit the database structure.
- Export now takes into account UTF-8 characters.
- Some tables, previously only available as PS, now also available as PDFs (if GhostScript is installed).
- Data entry forms can now be written as a PDF.
- Improved detection of R-path and added GhostScript-path.
- Fixed a problem with blancs in the path of PS tables.
- Other fixes.

## 5.00.19
- Fixed a potential null-pointer in the table builder if people wanted to use the filter wizard.
- Added JRuby helper scripts to use the CanReg5 conversions and grouping functionality on data not from CanReg. (See handbook.)
- Table builder now shows a warning if trying to build a table with no data.
- Fixed a name error in the changelog. Gonçalo Lacerda translated CanReg5 to Portuguese from Portugal.
- ICD10 codes will be generated even when checks are not performed, potential null pointer error if no name field was defined fixed.
- Updated the handbook.

## 5.00.18
- Fixed a bug in the pie chart builder where cancer groups with the same count of cases only counted once.
- Fixed a potential null-pointer error while accessing the lock-file.
- Updated the docs.
- Various bug fixes.

## 5.00.17
- Implemented a system to detect records not properly released from the server after an unclean break.
- Tablebuilder can now build tables without denominators.
- Users can now change the font and font size used in CanReg5.
- Tablebuilder automatically guesses population datasets to use in analysis based on the date of the stored sets.
- Database generator: Added user role column to the users table.
- Migrator: Added a migrator to add user roles.
- A Grade Field variable can now be automatically filled from the 6th digit in the morphology part of the ICD-O-3 codes, like Behaviour.
- Improved handling of null pointers in the system description editor.
- Fixed a bug where CanReg didn't launch if the working dir entry in the settings file was missing.
- Fixed a bug related to country specific locales.
- Fixed bugs in the population dataset system.
- Various bug fixes

## 5.00.16
- Portugese from Portugal added as langauge. (Thanks Gonçalo Lacerda)
- Language chooser in Option Frame now only displays translated languages.
- Fixed a potential null pointer error in the Population Datasets.
- DerbyDB engine updated to version 10.8.
- Tidied some old properties files.

## 5.00.15
- Fixed a nullpointer error in the rangefilter panel if the actionlistener had not been set.

## 5.00.14
- Fixed an import related bug where sometimes cases were missed during imort!
- The browser sorts by default by Incidence Date/PatientID/SourceRecordID depending on tables shown.
- Updated the doc.
- Other minor fixes.

## 5.00.13
- Added functionality in the system definition editor to detect running databases and changes that impacts on the database structure and warns the user about that.
- Reverted back to the old way of accessing the twitter rss feed.
- Logo updated.
- Updated documentation and roadmap.
- Other bug fixes.

## 5.00.12
- Tables for "age specific cases per 100.000" and "age specific cases" can now be written to a character separated file and opened in general spreadsheets for further work.
- Duplicate entries no longer show up in the list of favourite servers.
- Added automatic verification of short name of variables (database variable name) in the system editor.
- Better feedback while logging in. A progress bar shows up if things take long.
- Implemented a changelog-viewer to see what's new in the current version of CanReg.
- Updated handbook.
- Updated translations.
- Various fixes.

## 5.00.11
- Fixed a bug in the topography/morphology check where too many rare cases were detected.
- Fixed a bug in the table builder where text instead of numbers in age, sex, morphology, topography etc would break the table instead of give a warning.
- Added a warning message when using the "Overwrite" option during import.
- Fixed a bug where csvreader was attempted closed even when null.
- Fixed a bug where windows programs could't detect the line endings of exported files (case listings/dictionaries).
- Other minor fixes.

## 5.00.10
- Implemented export facilities to get data in a fixed width file following the NAACR 1946 v11.3 format from CanReg to SEER*prep and then on to SEER*stat.
- System editor GUI is now using tabs to split up variables, dictionaries, groups, etc...
- Improved scroll speed in system editor.
- Fixed bug in system editor where you needed to click several times on arrows if there were hidden variables involved.
- Fixed a bug where one couldn't add new variables after having removed some.
- After adding elements to the database structure editor the relevant editor opens.
- Replaced the old Twitter RSS URL with a more generic one using the Twitter API.
- Updated the French translation.
- Optimized some code.
- Other bugfixes.

## 5.00.09
- Fixed a bug where the last character of some lines in the export file went missing.
- Fixed a bug where user couldn't save dictionary when a it only contained one entry.
- Fixed a bug where no error message was displayed when records were locked and tried to open.
- Removed warning message if no encoding is detected for dictionary during import.
- Removed most generic exceptions and replaced them with specific ones.
- Other bug fixes

## 5.00.08
- Updated topography and morphology check.
- Patients comparator implemented.
- Internationalized pop up menus.
- Added functionality to convert CanReg4 system definitions in batch mode using --corvert <.def-file> [encoding] as arguments.
- Updated French translation.
- Updated Chinese translation.
- Updated Spanish translation.
- Handbook is now using the book-layout (instead of article).
- Updated about.html
- Other small fixes.

## 5.00.07
- The database can now be encrypted with 56-bit DES using a minimum 8 character long boot password. The user must then provide this password during every server launch.
- All server calls now handles server disconnects and requests users to log in again. This should end problems on laptops falling asleep.
- The CanReg server can now be launched in single user mode without RMI (network calls).
- Launch server no longer hangs if XML contains an invalid standard variable name.
- More info shown about the database elements during migration/tailoring.
- Person Search and duplicate search renamed to Duplicate Patient Search.
- New source added to tumour by default on creation of new tumour.
- PatientID shows up as a title of the recordeditor when the patient has been assigned an ID.
- Improved the preview while importing data. Now properly supports other separating characters. No longer editable.
- Fixed a bug in the logout mechanism that would not redraw the desktop after logout.
- Fixed a bug in the dictionary editor where a series of only codes - no labels were accepted, but not added to the database.
- Improved handling of already running servers while launching a new one.
- More consistent layout in the record editor.
- R table builder allows for null as pops or incs. Better handling of nullpointers.
- Updated the R test script.
- Better exception handling.
- Chinese translation started.
- Other bug fixes.

## 5.00.06
- Implemented a table builder that calls R with any user specified standard variables.
- AgeSpecific incidence curves (linear and semi log) functionality implemented using R. (Thanks to Anahita Rahimi.)
- TableBuilder: user can now write many different file formats depending on what the various table builders support, PDF, PS, SVG, PNG, WMF, HTML etc.
- CanReg chart viewer implemented. Tables supporting this can be previewed directly in CanReg.
- You can now join all 3 tables in the browse/export/frequency tools.
- Improved error messages when filters are incorrect.
- Range can now be formed by any variables that is included in an index.
- Added code to migrate the database to 5.00.06 - add foreign keys etc. to speed up 3 way join
- Fixed some bugs in the population pyramid where totals showed up as 0s and the population name contained the name of one year of the population data set.
- Fixed a bug where a resultset was not closed properly
- Added functionality to create indexes and keys in a database.
- Added more variables to the import options.
- Implemented a simple pie chart of 10 most common cancers.
- Implemented a system to copy graphics from (and to) CanReg.
- PopPyramid now allows editing of the chart and printing using the ChartPanel from JFreeChart with my added SVG writer using Batik.
- PDS editor now displays male blue and women red.
- FastFilter now clears the filter if user changes dictionary.
- TableBuilder: fixed a bug where pending cases would show up in some of the tables, improved the performance of the filter.
- TableBuilderInternalFrame can now call HTML writers.
- Check Topo/morpho no longer breaks down if Morpho don't have a 4 digit code, but rather returns an error message.
- Password now kept as char array through the entire login process for security purposes.
- Using stringbuilders in CanRegDAO.
- Special characters no longer show up in ICD10 codes.
- Fixed a bug where comments in the ICD03to10 lookup file caused problems.
- Path to R installation added to the Options Pane.
- Implemented automatic detection of (one of the) user's R installations.
- View work files now uses platform independent system calls to open the folder view.
- CheckResult.Missing not displayed.
- Improved the handling of deletion of source records.
- Open backup folder now uses cross platform system calls.
- Filter is now cleared in the dictionary element chooser after a selection has been made.
- Mouse pointer also returns to normal if you view the charts in the built in chartviewer.
- common.Tools: better handling of null pointers.
- Created a TableBuilderFactory to encapsulate the definitions of the various table builders.
- Refactored and tidied some code.
- Other bug fixes

## 5.00.05
- Translated to Spanish by Graciela Cristina Nicolas.
- Implemented Topography/Morphology check.
- Fixed a memory leak during export.
- Install new system definition frame now detects backups in the same folder as the XML to streamline the initial installation process.
- Standard dictionaries are now filled with standard codes when the database is created.
- If you start CanReg with the registry code as argument it launches only this server - not the client.
- Updated the Age/Morphology, Age/Topography, Grade checks.
- Fixed a bug where dates would not be reported as missing although flagged as mandatory variables.
- Implemented system to request focus after pop up menu. 
- The user can now press '?' to get the dictionary chooser.
- Browse and openFile updated. Now using java.awt.Desktop if possible - falling back on BareBonesBrowserLaunch if necessary.
- Updated the BareBonesBrowserLaunch class.
- The panels are now using the interfaces instead of implementations.
- Added a tray icon to show that the CanReg server is running.
- A system for shutting down the server properly put in place.
- LoginInternalFrame: the Launch server button gets reactivated if you modify the server code.
- System Tray notifications and popups implemented.
- Shows login frame after successfully installed system definition.
- Internationalized the splash screen messages.
- Updated the demo system, TRN.xml
- Javadoc expanded.
- Added some protection from nullpointers.
- Added some tooltips.
- Various fixes.

## 5.00.04
- Fixed the "dropped result set while browsing" bug
- Population data set editor improved.
- Added pyramids directly in the editor for immediate feedback.
- Population Pyramids in the PDS editor can now be saved as PNGs.
- Copy and paste menu for the population data set implemented.
- Improved layout of Export/report frame.
- Improved the layout of the import screen. (Added a scrollbar.)
- Registrar can no longer import files.
- Copy and paste menu for (most) text fields implemented.
- Fixed bug in system description affecting text areas.
- CanReg launch4j project created to facilitate launch on Windows machines.
- Started refactoring and updating tables and table builders.
- Refactored the cachingtableapi out of the main canreg-tree.
- Made sure old resultsets are properly dropped.
- Import complete dictionary no longer shows message as error but warning when no encoding is detected.
- The list of Population Data Sets are now updated in real time if entries are added/updated or deleted.
- Export of sources attached to a tumour table is now (properly) implemented. 
- Sources' variable names are now numbered if more than 2.
- Integrated postcript-viewer test.
- TextArea of backupframe no longer editable.
- Tidied some exception handling.
- Tweaked the build.xml.
- Implemented a calculate age conversion.
- Converter and checker now only depends on the standardvariablenames.
- Added code to select a specific data element from the variableschooserpanel.
- Comments added.
- Varions fixes.

## 5.00.03
- Turkish bug fixed. Changed all calls to toUpperCase() to a standardized static toUpperCaseStandardize() located in the Tool class. Default upper case and lower case locale set to ENGLISH.
- Merged the handbook and the manual into one PDF that can be updated independent of the CanReg releases.
- Frequencies by Year table can now be written to CSV file.
- Improved the layout of the ExportFrame.
- Export/report and Frequencies by year and now appends the .csv/.txt if the user does not specify this.
- DictionaryEntry can now be added to a tree to be sorted by either code or description.
- The dictionary chooser put in place. Users can now sort dictionary codes by either description or code.
- Implemented a filter for the dictionary element chooser using the Glazed Lists library http://sites.google.com/site/glazedlists/
- DictionaryImporter: Fixed a bug that added a space to the label of dictioanries imported from CR4.
- GUI for the Index-editor implemented. Fixed an update-bug in the database structure editor.
- Fixed a bug where the range sometimes did not work when a join of two tables were accessed.
- Group name now shows up in group editor.
- Import: performance fixes and tidied some code.
- Fixed some potential null-pointer errors.
- Fixed some localization issue.
- Auto detection of file encoding now works.
- FastFilter now uses the new dictionary element chooser.
- Removed the cancel option from "do you want to close"...
- Logging more info if something goes wrong during login.
- Added an easy access list of tables.
- Added links to news items in the "latest news" browser.
- Fixed a bug in the conversion from ICD O 3 to ICD10 where no ICD10 would be generated for some rare morphologies.
- No longer displays patient record numbers but patent ids as results of the person search.
- Implemented the GUI to let the user select types of algorithms for each variable in the person search, like alpha, number and date as well as soundex.
- Improved the database structure editor.
- Implemented user selectable types of algorithms for each variable in the person search, like alpha, number and date as well as soundex. This can be stored in the system definition XML file.
- Implemented a better way to store the person searcher in an XML.
- Updated the about.html. 
- Table builder and export/report now launches faster.
- More info button added to the welcome frame.
- Latest News menu option: Added functionality to read the CanReg Twitter/RSS feed directly from the program.
- Check to see if a standard variable is already mappe to a variable in the database during system setup/tailoring.
- DatabaseStructure editor now displays a warning message if minimum required variables are not in place.
- Improved the GUI of the database variable editor screen.
- Code: Added override annotations, replaced some printstacktraces with proper logging of errors, replaced vectors with lists
- Fixed a bug where the compound dictionaries did not detect faulty (truncated) codes.
- Variable names are sorted in the rangefilter and the fastfilter.
- Updated the welcome frame.
- Performance improvements.
- Updated the about box.

## 5.00.02
- Fixed a bug when the standard variable is a string of 0 lenght.
- Tidied some code.
- Added a menu option to file bug/issue reports.
- Dictionary Editor: Now uses StringBuilder to improve performance and allow for editing of bigger dictionaries.
- Handbook: Updated FAQ

## 5.00.01
- Database: fixed a bug where some filters didn't work when joining two (or more) tables.
- Import: handles better errors when one line does not have enough elements, the apache licenced csvreader now used to parse the infile.
- Database: fixed a memory leak issue, improved efficiency of import function, improved error handling
```

---

*[← Previous: 15. About & Acknowledgments](15-about.md) | [Table of Contents](README.md)*
