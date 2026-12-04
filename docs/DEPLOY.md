# Deploying Séance

This guide takes a fresh Ubuntu VPS (tested target: Hostinger KVM 2, 2 vCPU, 8 GB RAM) to a live HTTPS
URL. The stack is two containers from `deploy/docker-compose.yml`: `seance` (the app, never exposed
directly) and `caddy` (HTTPS on ports 80 and 443, reverse proxy to `seance:8080`).

Commands that start with `$` run on the server. Replace `alice` with your user name and `203.0.113.7`
with your server's IP address.

## 1. Create a non-root sudo user

Log in as root once (the provider shows the root password or key), then:

```sh
$ adduser alice
$ usermod -aG sudo alice
```

## 2. Set up SSH key login

On **your own computer** (skip `ssh-keygen` if you already have a key):

```sh
ssh-keygen -t ed25519
ssh-copy-id alice@203.0.113.7
ssh alice@203.0.113.7        # must log in without a password prompt
```

Without `ssh-copy-id` (Windows), append the content of `~/.ssh/id_ed25519.pub` to
`/home/alice/.ssh/authorized_keys` on the server (directory mode 700, file mode 600, owned by `alice`).

## 3. Disable password and root SSH login

Keep your current session open until you have tested a new login.

```sh
$ sudo tee /etc/ssh/sshd_config.d/99-hardening.conf > /dev/null <<'EOF'
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
EOF
$ sudo systemctl restart ssh
```

From your computer, open a **second** terminal and check `ssh alice@203.0.113.7` still works.

## 4. Allow only ports 22, 80 and 443 with ufw

```sh
$ sudo ufw default deny incoming
$ sudo ufw default allow outgoing
$ sudo ufw allow 22/tcp
$ sudo ufw allow 80/tcp
$ sudo ufw allow 443/tcp
$ sudo ufw allow 443/udp
$ sudo ufw enable
$ sudo ufw status
```

Docker publishes container ports through its own iptables rules. Only `caddy` publishes ports (80 and
443), so nothing else is reachable from outside.

## 5. Install Docker Engine and the Compose plugin

Follow Docker's apt instructions for Ubuntu (<https://docs.docker.com/engine/install/ubuntu/>):

```sh
$ sudo apt-get update
$ sudo apt-get install -y ca-certificates curl git
$ sudo install -m 0755 -d /etc/apt/keyrings
$ sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
$ echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
$ sudo apt-get update
$ sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
$ sudo usermod -aG docker alice     # then log out and back in
$ docker compose version
```

## 6. Clone the repository

```sh
$ cd ~
$ git clone https://github.com/DeveshLokare/seance.git seance
$ cd seance
```

## 7. Create `deploy/.env`

```sh
$ cp deploy/.env.example deploy/.env
$ chmod 600 deploy/.env
$ nano deploy/.env
```

Set at least `SITE_ADDRESS`: your domain (with an A record pointing at the server), or
`203.0.113.7.sslip.io` if you have no domain. Set `SEANCE_LLM_API_KEY` to an OpenRouter key to explain
programs other than the bundled samples. Every other variable has a working default, described in the
file. `deploy/.env` is ignored by git; never commit it.

## 8. Start the stack

```sh
$ cd deploy
$ docker compose up -d --build
$ docker compose ps          # seance should become "healthy", then caddy starts
```

The first build downloads Maven dependencies and takes a few minutes.

## 9. Run the smoke test

From the server or your computer:

```sh
scripts/smoke-test.sh https://your-site-address
```

or on Windows: `scripts\smoke-test.ps1 https://your-site-address`. It checks health (GnuCOBOL
available), the samples, a translation, a 50-run verification, and an explanation, and prints the time of
each request. Any failure names the failed check and exits non-zero.

## Logs

```sh
$ cd ~/seance/deploy
$ docker compose logs -f seance       # the app
$ docker compose logs -f caddy        # certificates and proxy
```

Logs are rotated: 3 files of 10 MB per service. Submitted programs appear in logs only as a hash and a
length.

## Redeploy

```sh
$ cd ~/seance
$ git pull
$ cd deploy
$ docker compose up -d --build
```

Then run the smoke test again.

## Continuous deployment

`.github/workflows/deploy.yml` redeploys automatically after every successful CI run for a push to
`main`, and on demand (Actions → Deploy → Run workflow). It always deploys one exact commit:

- after CI, the commit CI tested (`github.event.workflow_run.head_sha`);
- for a manual run, the commit the run started from (`github.sha`, the tip of `main` at that moment).

It connects over SSH and runs this in `~/seance` on the server, with `<sha>` replaced by that commit's
full 40-character SHA:

```sh
git fetch --all && git reset --hard <sha> && docker compose -f deploy/docker-compose.yml up -d --build
```

then waits for `/api/health` and runs `scripts/smoke-test.sh` against the site from the GitHub runner.
The job fails if the smoke test fails. `git reset --hard` discards local edits to tracked files on the
server; `deploy/.env` is ignored by git and is left alone. The workflow is **off** until you set
`DEPLOY_ENABLED` (step 5 below). Finish sections 1 to 9 first, so the stack already runs by hand.

### 1. Create a dedicated deploy key

On **your own computer**, create a key used only by GitHub Actions, with no passphrase:

```sh
ssh-keygen -t ed25519 -N "" -C "seance-github-deploy" -f seance_deploy
```

This writes `seance_deploy` (private key, goes into a GitHub secret) and `seance_deploy.pub` (public
key, goes on the server). Do not reuse your personal key.

### 2. Authorize it on the server

The deploy user is the user that owns `~/seance` and is in the `docker` group (`alice` in this guide).
Append one line to `/home/alice/.ssh/authorized_keys`, with `restrict` in front of the content of
`seance_deploy.pub`:

```sh
$ nano ~/.ssh/authorized_keys
restrict ssh-ed25519 AAAAC3...rest-of-the-public-key... seance-github-deploy
```

`restrict` turns off port, agent and X11 forwarding and terminal allocation for this key; running a
command still works. Keep the file mode at 600 and the directory at 700. Check it from your computer:

```sh
ssh -i seance_deploy alice@203.0.113.7 'cd ~/seance && git log -1 --oneline'
```

Membership of the `docker` group is equivalent to root on the server, so treat this key as a root
credential: keep it only in the GitHub secret, and remove the line from `authorized_keys` to revoke it.

### 3. Pin the server's host key

The workflow connects with `StrictHostKeyChecking=yes` and only trusts the host key you give it. Get the
key from your computer:

```sh
ssh-keyscan -t ed25519 -p 22 203.0.113.7 > known_hosts_seance
ssh-keygen -lf known_hosts_seance
```

The second command prints the fingerprint (`SHA256:...`). Compare it with the fingerprint shown by the
server itself, through a channel `ssh-keyscan` cannot fake: in the Hostinger panel open the VPS's
browser terminal and run

```sh
$ ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub
```

Use the file only if both fingerprints match. If you use a non-standard SSH port, `ssh-keyscan -p <port>`
writes the line as `[203.0.113.7]:<port> ssh-ed25519 ...`; keep it exactly like that.

### 4. Add the secrets and variables in GitHub

In the repository, open **Settings → Environments**, create the environment `production` (optionally
with required reviewers or a `main`-only branch rule), and add these **environment secrets**:

| Secret | Value |
|---|---|
| `VPS_HOST` | the server's IP address or host name, exactly as used in `ssh-keyscan` |
| `VPS_PORT` | the SSH port, for example `22` (empty means 22) |
| `VPS_USER` | the deploy user, for example `alice` |
| `VPS_SSH_KEY` | the whole content of the private key file `seance_deploy`, including the `BEGIN` and `END` lines |
| `VPS_KNOWN_HOSTS` | the whole content of `known_hosts_seance` |

Under **Settings → Secrets and variables → Actions → Variables**, add the repository variable
`SITE_URL`, the public base URL without a trailing slash (for example `https://seance.example.com`, or
`https://203.0.113.7.sslip.io`). Then delete `seance_deploy` from your computer, or keep it in a
password manager.

The OpenRouter key is **not** a GitHub secret. It stays only in `deploy/.env` on the server.

### 5. Turn it on

Add the repository variable `DEPLOY_ENABLED` with the value `true`. Start a first deploy from
**Actions → Deploy → Run workflow** on `main` and check that every step is green. From then on, every
push to `main` that passes CI is deployed. To pause deployments, set `DEPLOY_ENABLED` to `false`.

Deploys never overlap (the workflow uses one concurrency group, and a queued deploy waits for the
running one). Each deploy builds the commit it was started for, so a deploy queued behind another never
picks up a newer commit that CI has not finished testing. After a deploy the server's local `main` points
at that commit (a later `git pull` still fast-forwards). To roll back, run `git reset --hard <older-sha>` and
`docker compose -f deploy/docker-compose.yml up -d --build` in `~/seance` by hand, or re-run an older
Deploy run from the Actions tab.

## Troubleshooting

**No certificate / browser shows a TLS error.** Run `docker compose logs caddy`. Caddy needs:

- DNS: the domain's A (and AAAA, if any) record must point at this server. Check with
  `dig +short your-domain`. An AAAA record pointing elsewhere breaks issuance.
- Ports 80 and 443 open: `sudo ufw status` must list both, and the provider's firewall (if it has one)
  must allow them too. The ACME challenge arrives on port 80.
- No domain? Use `SITE_ADDRESS=203.0.113.7.sslip.io` (your IP with dots), which resolves to your IP
  without any DNS setup, then `docker compose up -d` again.

Let's Encrypt rate-limits repeated failures; fix the cause before restarting many times.

**Every verification fails and the logs show "Permission denied" when running COBOL.** cobc builds the
program, but the binary cannot run because `/tmp` is mounted `noexec`. The `seance` service must mount
`/tmp:exec,size=512m` (as in `deploy/docker-compose.yml`); with plain `docker run` use
`--tmpfs /tmp:exec,size=512m`. Do not point `SEANCE_WORK_DIR` outside `/tmp`, because the rest of the
container file system is read-only.

**`seance` never becomes healthy.** `docker compose logs seance` shows start-up errors. A bad setting
fails start-up with a message naming the variable (for example a model ID without `:free`, or
`SEANCE_LLM_DAILY_CAP` outside 0 to 1000).

## Measurements

Recorded in task 15 of the web-app spec. **Local** numbers: the production image on Docker Desktop
(Windows 11, WSL 2 backend) with the Compose limits applied through `docker run` (`--read-only`,
`--tmpfs /tmp:exec,size=512m`, `--cpus 2`, `--memory 3g`, `--pids-limit 256`, `--cap-drop ALL`,
`no-new-privileges`), measured from the host with the client on the same machine, 2026-12-04.
**Live** numbers on the Target_Host are pending until the stack is deployed there.

| Measurement | Local | Live (Target_Host) |
|---|---|---|
| Peak memory of `seance`, 2 concurrent 50-run verifications of `tax-calculator` (largest sample) | 339 MiB (`docker stats`, 30 samples) | pending |
| Peak PIDs of `seance` in the same test | 82 of 256 | pending |
| Two concurrent 50-run verifications of `tax-calculator` | both PASSED, 3.2 s each, 3.5 s for the pair | pending |
| Static assets, total before compression | 37,961 bytes (budget 300 KB) | same |
| Static assets fetched (`/`, `app.js`, `styles.css`, `favicon.svg`) | 84 ms | pending |
| Page load (`load` event), empty cache | not measured (no browser in the measuring session) | pending |
| Image size | 705 MB | same |

Per sample (translate time as seen by the client; verify times include a fresh cobc compile and the
child JVM start):

| Sample | Translate | Verify 50 runs | Verify 100 runs |
|---|---|---|---|
| compound-interest | 51 ms | 1.4 s | 1.6 s |
| grade-calculator | 47 ms | 1.6 s | 2.1 s |
| payroll | 37 ms | 1.6 s | 1.3 s |
| savings-goal | 11 ms | 1.3 s | 0.9 s |
| simple-interest | 17 ms | 0.9 s | 0.9 s |
| tax-calculator | 38 ms | 0.8 s | 1.3 s |

Live: pending (run `scripts/smoke-test.sh https://<site>` and the measurements above on the VPS).
