*[← Previous: 6. Analysis & Reports](06-analysis.md) · [Table of Contents](README.md) · [Next: 8. Frequently Asked Questions →](08-faq.md)*

---

# 7. Management & Quality Control

### Back up and restore

<div class="flushleft">

Backup-functionality can be found under the Management menu.

</div>

#### Perform backup 

<div class="flushleft">

Under “Management” click “Backup”

</div>

<div class="center">

<img src="images/22.png" style="width:4.22917in;height:2.47917in" alt="image" />

</div>

<div class="flushleft">

Then click “Perform backup”. This creates the backup of the CanReg5
database on the server machine. If you are on the server machine, you
can see the files you created by clicking “Open folder containing
Backup”. It is stored in the **CanReg server** folder under Backup and 3
digit code of the registry and then the date of the backup. On my
machine, for example, it is `C:\Documents and Settings\morten\.CanRegServer\Backup\TRN\2009-01-14`.

</div>

#### Restore from backup 

<div class="flushleft">

If you are on the server machine you can restore the backup you created
above by clicking “Restore” in the “Management”-menu restore your
Registry definition, population dataset, dictionary codes and any data
from a CanReg5 backup.

</div>

You will probably perform this either:

- at first installation, or

- if re-installing on a new computer, or

- recovering from a lost or damaged computer situation.

There are two ways to do this. The easiest one is to use the tool
“Install new system” that we have access to when CanReg launches.

##### Restore with “Install new system”

Click “Install new system” and browse to the XML file describing this
system and click Open. If this is part of a backup CanReg will tell you
that a backup has been detected and asks you if you want to restore
this. Click yes and it will restore this.

##### Restore with “Restore from backup”-tool

<div class="center">

<img src="images/23.png" style="width:4.63542in;height:1.22917in" alt="image" />

</div>

Simply choose the folder corresponding to the backup you want to restore
using the “Browse” button or enter the path manually and the click
“Restore”. You need to specify the folder containing a folder with a
folder named your registry code. That is most of the time the date of
backup. In the example above we restore a backup from january 2009. If
you select the folder within this “date” folder you will get an error
message and the restore will not be performed.

### Manage users

<div class="flushleft">

The user manager is located under management – users:

</div>

<div class="center">

<img src="images/29.png" style="width:4.10417in;height:2.17708in" alt="image" />

</div>

#### Change your own password 

<div class="flushleft">

To change your own password, go to the Current user tab in the user
manager and enter your new password twice. (See figure
<a href="#fig:Change-your-own-pqd" data-reference-type="ref"
data-reference="fig:Change-your-own-pqd">1.1</a>.)

</div>

<div class="center">

<figure id="fig:Change-your-own-pqd">
<div class="centering">
<img src="images/30.png" />
</div>
<figcaption><span id="fig:Change-your-own-pqd"
data-label="fig:Change-your-own-pqd"></span>Change your own
password</figcaption>
</figure>

</div>

#### Database password

<div class="flushleft">

The CanReg5 database can be encrypted using DES or AES encryption with
keys up to 512 bits. To enable this you need to provide a minimum 8
characters long password on the “Database password” tab. (See figure
<a href="#fig:Set-database-password" data-reference-type="ref"
data-reference="fig:Set-database-password">1.2</a>.) This protects your
database in case somebody gets hold of it. The user will now be asked
for this password everytime she launches the server. (Once it is running
others can connect to the database as usual.) This is a one way
process - the only way to remove the encryption of your database is to
export all the data, build an empty database and import everything
again. The password can, however, be changed at any point in time.

</div>

<div class="flushleft">

Please note that if you loose this password you loose access to all the
data in CanReg! (And it is nothing that can be done about it.)

</div>

<div class="flushleft">

This functionality is only available to users with supervisor access.

<figure id="fig:Set-database-password">
<div class="centering">
<img src="images/databasePassword.png" />
</div>
<figcaption><span id="fig:Set-database-password"
data-label="fig:Set-database-password"></span>Set database
password</figcaption>
</figure>

</div>

With **Java 25**, unlimited-strength AES encryption is built in — you
no longer need to download separate Java Cryptography Extension (JCE)
policy files.

#### User manager 

<div class="flushleft">

If you are logged in with Supervisor rights you have access to the User
manager part of the user manager. (See figure
<a href="#fig:User-manager" data-reference-type="ref"
data-reference="fig:User-manager">1.3</a>.) This allows you to add and
delete users. Each user has their own login name, password and
permission level.

</div>

- A Supervisor can use all options;

- A Registrar can perform most of data entry except to confirm rare
  cases or possible duplicates. Changing the Dictionary and User
  Administration (adding users, changing user levels) are also
  prohibited.

- An Analyst cannot make any changes to the database. Only analysis
  options are available.

- An **API** user (`5.00.47ALPHA`) is dedicated to automated REST API
  submissions (see Chapter 11). API users authenticate against the
  CanReg5 REST API, write only to their own isolated holding database
  (`HOLDING_<registryCode>_<userName>`), and are blocked from logging in
  to the desktop client.

<div class="center">

<figure id="fig:User-manager">
<div class="centering">
<img src="images/31.png" />
</div>
<figcaption><span id="fig:User-manager"
data-label="fig:User-manager"></span>User manager</figcaption>
</figure>

</div>

<div class="flushleft">

To add a new user, click “Add user” and fill in the user’s login name.
This creates a new user with default **Analyst** permissions. To change
this, select the user, pick the appropriate user right level, and click
“Update user”.

</div>

<div class="flushleft">

You can change a permission level for a user and hit "Update user", or
delete a user by selecting the user and then clicking the "Delete"
button. The default password of any user is its user name. This should
of course be changed at first login by the user himself.

</div>

### Quality control

#### Name and sex

![image](images/nameandsex.png)

Click the button "Show First names by Sex" to view all the names used in
your registry:

- Male names

- Female names

- Unisex names (used by both sexes)

You should periodically review these lists to check for obvious errors.

New names are automatically added to the lists.

However, if you have made corrections and some names are in the wrong
category, the supervisor can recreate the lists by clicking the second
button. In a network environment, only do this when nobody else is using
the program.

#### Person search<span class="medium"></span>

![image](images/duplicatesearch.png)

Registration number - range start and end.

CanReg5 `5.00.47ALPHA` includes an experimental **Fellegi-Sunter
probabilistic record linkage** engine alongside the legacy weighted
`DefaultPersonSearch`:

- **Unsupervised EM parameter estimation:** Estimates match (`m`) and
  non-match (`u`) probabilities and the prior match rate (`lambda`)
  directly from your registry data using Expectation-Maximization (EM) —
  no manual supervised training feedback is required. New or very small
  registries automatically fall back to curated cancer-registry
  cold-start priors.
- **International field comparators:** Supports Jaro-Winkler,
  Damerau-Levenshtein, phonetic algorithms, and transposed/partial date
  comparators.
- **Term-frequency (TF) weighting & missing values:** Rare matching
  names contribute more evidence than common surnames, and missing or
  unknown values are treated neutrally (zero weight) instead of
  penalizing valid partial matches.
- **Multi-pass disjunctive (`OR`) blocking & dual thresholds:** Faster
  candidate generation with fewer missed duplicates, separating pairs
  into a **Clerical review** zone and a high-confidence **Probable
  match** zone (both remain subject to human registrar confirmation),
  with per-field match weight breakdowns.

##### Advanced

Change weights and search variables.

![image](images/advancedduplicatesearch.png)

##### EM Parameters (`5.00.47ALPHA`)

The new **EM Parameters** tab displays the statistical linkage model:

- **Model Summary:** Model status, prior match rate (`lambda`),
  clerical review / probable match thresholds, and active term-frequency
  tables.
- **Variable EM Probabilities & Log-Likelihood Weights:** Per-variable
  algorithm, TF flag, `m`/`u` probabilities across comparison levels
  (`Exact`, `High`, `Low`, `Disagree`), and resulting bit weights.
- **Multi-Pass Blocking Rules:** Pass/rule name, blocking keys, and
  maximum bucket cap.

##### Results

Results from the search appears here as potential duplicates are found.

![image](images/personsearchresults.png)

### Options

![image](images/options1.png)

#### Language

Change the program language and date format (for data entry) of CanReg5.
(You need to restart your CanReg5 system if you change program
language.) The date format can be any format specified by a text string
using dd for days, MM for months, and yyyy for year, for example:
“yyyyMMdd” (the default), “dd/MM/yyyy”, or “MM.dd.yyyy”.

#### Look & Feel

CanReg5 `5.00.47ALPHA` upgrades **FlatLaf to 3.5.4** for crisp HiDPI
Swing rendering and adds native **FlatMacLightLaf** / **FlatMacDarkLaf**
themes alongside **FlatLightLaf**, **FlatDarkLaf**, Solarized, and
High Contrast themes. Font family selection now uses an editable
dropdown, and Look & Feel changes can apply live without restarting
CanReg5. On macOS, CanReg5 integrates with the native screen menu bar,
Dock icon, **Preferences (`Cmd+,`)**, and safe **Quit (`Cmd+Q`)**.

You need to restart your CanReg5 system if a specific font or platform
setting prompts you to do so.

##### Change font

Set the font size to sizes from Small to Big.

##### Change font style

You can set the font of CanReg by typing the name of the font you want
to use in the Font name text box. (To find out what fonts you have
installed on your Windows system you can take a look at the Fonts
section on your Windows Control Panel.) You can use this if the default
font doesn’t contain all the characters you would like to use or if you
just prefer the look of another font.

##### Show only outline

The “Show only outline of windows while moving” will increase the
performance of the user interface of CanReg. Tick this if moving windows
around the screen is slow.

##### \[NEW\] Data Entry Version

Here you can choose between the “New Version” of the data entry form and
the original version.

<div class="center">

<figure id="fig:data-entry-new" data-latex-placement="h">
<div class="centering">
<img src="images/DataEntryNew.png" style="width:60.0%" />
</div>
<figcaption><span id="fig:data-entry-new"
data-label="fig:data-entry-new"></span>The new data entry
form</figcaption>
</figure>

</div>

<div class="center">

<figure id="fig:data-entry-original" data-latex-placement="h">
<div class="centering">
<img src="images/DataEntryOriginal.png" />
</div>
<figcaption><span id="fig:data-entry-original"
data-label="fig:data-entry-original"></span>The original data entry
form</figcaption>
</figure>

</div>

##### \[NEW\]Show sources to the right side of tumours

This relates to the new version of the data entry form. Sources can
either be shown below or to the right of the tumours.

#### Periodic backup

![image](images/options12.png)

Reminder backup options

#### CanReg version

![image](images/options3.png)

Check whether a newer version of CanReg5 is available on **GitHub
Releases** (<https://github.com/IARC-CSU/CanReg5/releases>). Update
checks run non-blockingly in the background using semantic version
comparison so the Options dialog stays responsive. Click **Download
latest version** to open the GitHub downloads page, or **View
Changelog** to read release notes dynamically from GitHub (with
automatic fallback to the local `changelog.txt` when offline).

#### Paths

![image](images/options4.png)

Here you can set the paths to the various helper applications of CanReg.
(So far only “R” and GhostScript.)

# Appendix

---

*[← Previous: 6. Analysis & Reports](06-analysis.md) | [Table of Contents](README.md) | [Next: 8. Frequently Asked Questions →](08-faq.md)*
