# CanReg5 Headless Linux Server (`systemd`)

These sample `systemd` unit templates run CanReg5 as a standard Linux daemon without a desktop/X11 session, optionally paired with the standalone CanReg5 REST API bound to `127.0.0.1`.

## 1. Create a Dedicated Service Account

```bash
sudo useradd --system --create-home --home-dir /var/lib/canreg5 --shell /usr/sbin/nologin canreg
sudo mkdir -p /opt/canreg5 /etc/canreg5
sudo chown -R canreg:canreg /opt/canreg5 /var/lib/canreg5
```

Extract `CanReg5-Linux.zip` into `/opt/canreg5` and ensure `CanRegServer.sh` is executable:

```bash
sudo chmod 755 /opt/canreg5/CanRegServer.sh
```

Place your registry XML definition and database under `/var/lib/canreg5/.CanRegServer/` (owned by `canreg:canreg`).

## 2. Configure Encrypted Database Boot Password (If Enabled)

Create a `0600` password file and reference it from `/etc/canreg5/<REGISTRY_CODE>.env` (replace `TRN` with your registry code):

```bash
sudo install -o canreg -g canreg -m 0600 /dev/null /etc/canreg5/TRN.dbpw
sudoedit /etc/canreg5/TRN.dbpw   # single line containing the boot password

sudo tee /etc/canreg5/TRN.env >/dev/null <<'EOF'
CANREG_DB_PASSWORD_FILE=/etc/canreg5/TRN.dbpw
# Optional JVM flags:
# CANREG_JAVA_OPTS="-Xms512m -Xmx2048m"
EOF
sudo chown canreg:canreg /etc/canreg5/TRN.env
sudo chmod 0600 /etc/canreg5/TRN.env
```

> **Security note:** Prefer `CANREG_DB_PASSWORD_FILE` over putting the plaintext password in `CANREG_DB_PASSWORD` or on the command line.

## 3. Install and Enable the CanReg5 Server Unit

```bash
sudo cp helpers/linux/canreg5-server@.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now canreg5-server@TRN.service
sudo systemctl status canreg5-server@TRN.service
sudo journalctl -u canreg5-server@TRN.service -f
```

`CanRegServer.sh` uses `exec`, so `systemctl stop` delivers `SIGTERM` directly to the JVM, allowing the shutdown hook to unbind the RMI service and cleanly shut down Derby Network Server.

### Useful CLI Options

```text
CanRegServer.sh --registry <CODE> [--host <addr>] [--port <rmiPort>]
                [--start-db-server] [--db-password-file <path>] [--help]
```

## 4. Optional: Enable the CanReg5 REST API Unit

1. Download `CanReg5-RestAPI-<version>.jar` from GitHub Releases and place it at `/opt/canreg5/rest-api/CanReg5-RestAPI.jar` (owned by `canreg:canreg`).
2. Create `/etc/canreg5/rest-api-TRN/application.properties` (mode `0600`, owned by `canreg:canreg`) defining `registryFilesFolder`, `dbConfigFilePath`, `bulkUploadDir`, and `bulkReportDir`.
3. Install and start the unit:

```bash
sudo cp helpers/linux/canreg5-rest-api@.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now canreg5-rest-api@TRN.service
```

The sample unit binds strictly to **`127.0.0.1:8080`**. To accept remote hospital/lab submissions, terminate **TLS (HTTPS)** at a reverse proxy (e.g., nginx or Caddy) forwarding to `http://127.0.0.1:8080`.
