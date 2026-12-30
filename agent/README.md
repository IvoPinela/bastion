# Bastion network scanner

Runs inside the house, finds devices and open TCP ports with Nmap, and uploads the result to the Bastion backend.
It does host discovery and port checks only: no scripts, version probes, OS detection, exploitation or password guessing.

Only scan networks you own or are authorised to scan.

## Requirements

- Python 3.13
- [Nmap](https://nmap.org/download) installed by you, including Npcap (offered by the Windows installer).
  Npcap is needed to read MAC addresses, and devices are identified by MAC.

## Setup

From the repository root:

```powershell
python -m venv .venv
.venv\Scripts\python -m pip install -r agent\requirements.txt
Copy-Item agent\.env.example agent\.env
```

Edit `agent\.env`:

| Variable | Meaning |
|---|---|
| `BASTION_API_URL` | Backend URL. HTTPS is required, except for `localhost`, `127.0.0.1` and `[::1]`. |
| `BASTION_SCANNER_TOKEN` | Token from registering the scanner. Keep it secret. |
| `BASTION_RANGES` | Comma separated ranges, for example `192.168.1.0/24`. |
| `BASTION_NMAP_PATH` | Optional absolute path to `nmap.exe`. |

Ranges must be inside `10.0.0.0/8`, `172.16.0.0/12` or `192.168.0.0/16`, each `/22` or smaller and at most
4096 addresses in total. Anything else stops the scanner before Nmap starts.

## Run

```powershell
Set-Location agent
..\.venv\Scripts\python -m bastion_scanner --dry-run   # scan and print, no upload
..\.venv\Scripts\python -m bastion_scanner             # scan and upload
```

The scanner runs once. Use Windows Task Scheduler to repeat it.

## Behaviour to know about

- Hosts without a MAC address are skipped and counted. This includes the computer running the scanner and
  hosts reached through a router.
- Hosts that exceed the 5 minute host timeout are skipped, so their ports are not wrongly marked as closed.
- Only the 1000 most common TCP ports are checked. Service names are Nmap's guess from the port number.
- The guard checks address ranges, not which network you are on. Another network can use the same private
  range, so do not run the scanner on a laptop connected to a network you are not authorised to scan.
- Device names and vendors are untrusted. Control characters are removed, but consumers must still treat them as data.

## Tests

No network access or Nmap is needed.

```powershell
.venv\Scripts\python -m pytest agent
```
