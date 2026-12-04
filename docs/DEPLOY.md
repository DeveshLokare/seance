# Deploying Séance

This guide takes a fresh Ubuntu VPS (tested target: Hostinger KVM 2, 2 vCPU, 8 GB RAM) to a live HTTPS
URL. The stack is two containers from `deploy/docker-compose.yml`: `seance` (the app, never exposed
directly) and `caddy` (HTTPS on ports 80 and 443, reverse proxy to `seance:8080`).

Provider images may not be the Ubuntu version you picked (check with `lsb_release -a`); the guide works
on Ubuntu 22.04 and 24.04.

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
Logged in as `alice`, you can do it without an editor. The first line adds a newline in case the file
does not end with one; replace the second line's key with your own public key:

```sh
$ echo >> ~/.ssh/authorized_keys
$ echo 'ssh-ed25519 AAAA... comment' >> ~/.ssh/authorized_keys
```

Use `>>`, not `>`: `>` replaces the file and removes every key already in it. If you use nano instead,
Ctrl+V is not paste (use right-click or Ctrl+Shift+V in Windows Terminal), and Ctrl+Z suspends nano
(type `fg` to return to it).

## 3. Disable password and root SSH login

Keep your current session open until you have tested a new login.

The file name starts with `00` because sshd uses the first value it reads for each setting, files in
`/etc/ssh/sshd_config.d/` are read in alphabetical order, and provider images can set
`PasswordAuthentication yes` in a file such as Hostinger's `50-cloud-init.conf`, which would otherwise win.

```sh
$ sudo tee /etc/ssh/sshd_config.d/00-hardening.conf > /dev/null <<'EOF'
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
EOF
$ sudo sshd -t && sudo systemctl restart ssh
```

`sshd -t` checks the configuration first, so sshd is only restarted if the configuration is valid and a
typo cannot lock you out. Then check the values sshd actually uses:

```sh
$ sudo sshd -T | grep -Ei 'passwordauthentication|kbdinteractive|permitrootlogin'
```

All three must print `no`.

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

If you ticked the provider's "Docker Manager" option when setting up the VPS, Docker may already be
installed. Check first:

```sh
$ docker compose version
```

If it prints a version, skip the installation: only run `sudo usermod -aG docker $USER`, then log out
and back in.

Otherwise, follow Docker's apt instructions for Ubuntu (<https://docs.docker.com/engine/install/ubuntu/>):

```sh
$ sudo apt-get update
$ sudo apt-get install -y ca-certificates curl git
$ sudo install -m 0755 -d /etc/apt/keyrings
$ sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
$ echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
$ sudo apt-get update
$ sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
$ sudo usermod -aG docker $USER     # then log out and back in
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

From the server or your computer, passing the URL without a trailing slash:

```sh
scripts/smoke-test.sh https://your-site-address
```

On Windows, `bash scripts/smoke-test.sh` can fail with a WSL error `execvpe /bin/bash failed` when the
default WSL distribution is `docker-desktop`. Use the PowerShell script instead:

```powershell
.\scripts\smoke-test.ps1 https://your-site-address
```

If script execution is blocked, run
`powershell -ExecutionPolicy Bypass -File .\scripts\smoke-test.ps1 https://your-site-address`.

The smoke test checks health (GnuCOBOL available), the samples, a translation, a 50-run verification,
and an explanation, and prints the time of each request. Any failure names the failed check and exits
non-zero.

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

On **your own computer**, in a folder outside the repository (so the key can never be committed),
create a key used only by GitHub Actions, with no passphrase:

```sh
ssh-keygen -t ed25519 -N "" -C "seance-github-deploy" -f seance_deploy
```

In Windows PowerShell, `-N ""` may not pass an empty passphrase correctly: leave out `-N ""` and press
Enter twice at the passphrase prompt.

This writes `seance_deploy` (private key, goes into a GitHub secret) and `seance_deploy.pub` (public
key, goes on the server). Do not reuse your personal key.

### 2. Authorize it on the server

The deploy user is the user that owns `~/seance` and is in the `docker` group (`alice` in this guide).
Append one line to `/home/alice/.ssh/authorized_keys`, with `restrict` in front of the content of
`seance_deploy.pub`:

```sh
$ echo >> ~/.ssh/authorized_keys
$ echo 'restrict ssh-ed25519 AAAAC3...rest-of-the-public-key... seance-github-deploy' >> ~/.ssh/authorized_keys
```

Use `>>`, not `>`, as in section 2. `restrict` turns off port, agent and X11 forwarding and terminal
allocation for this key; running a command still works. Keep the file mode at 600 and the directory at
700. Check it from your computer:

```sh
ssh -i seance_deploy alice@203.0.113.7 'cd ~/seance && git log -1 --oneline'
```

Windows OpenSSH does not expand `~\` in `-i` paths (it fails with `tilde_expand: No such user`); in
PowerShell use `-i $HOME\path\to\seance_deploy`.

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

Use the file only if both fingerprints match. The Hostinger browser terminal may not work once root SSH
login is disabled; in that case run the command in your normal SSH session.

On Windows, `ssh-keyscan` from the built-in OpenSSH can fail with
`choose_kex: unsupported KEX method sntrup761x25519-sha512@openssh.com`. Also, in Windows PowerShell 5.1
`>` writes UTF-16, which SSH cannot read; use `| Set-Content -Encoding ascii known_hosts_seance` instead.

**Alternative that works from any OS.** Print the `known_hosts` line on the server itself:

```sh
$ echo "203.0.113.7 $(cut -d' ' -f1,2 /etc/ssh/ssh_host_ed25519_key.pub)"
```

Confirm it by comparing the fingerprint from the server

```sh
$ ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub
```

with the ED25519 fingerprint your computer has trusted since its first login:

```sh
ssh-keygen -l -F 203.0.113.7
```

If they match, the printed line is the value of `VPS_KNOWN_HOSTS` (save it as `known_hosts_seance`).

If you use a non-standard SSH port, `ssh-keyscan -p <port>` writes the line as
`[203.0.113.7]:<port> ssh-ed25519 ...`; keep it exactly like that (with the alternative, write the
`[203.0.113.7]:<port>` prefix yourself).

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
**Live** numbers: the Compose stack on the Target_Host (`https://200.97.177.16.sslip.io`), measured on 2026-12-04 from a client in India over the internet, so request times include the network round trip.

| Measurement | Local | Live (Target_Host) |
|---|---|---|
| Peak memory of `seance`, 2 concurrent 50-run verifications of `tax-calculator` (largest sample) | 339 MiB (`docker stats`, 30 samples) | 303 MiB of 3 GiB (30 samples over 3 concurrent pairs; idle 266.8 MiB; `caddy` 12.7 MiB) |
| Peak PIDs of `seance` in the same test | 82 of 256 | 67 of 256 (idle 37; `caddy` 8) |
| Two concurrent 50-run verifications of `tax-calculator` | both PASSED, 3.2 s each, 3.5 s for the pair | both PASSED, 0.8 and 0.9 s on the server, 1.2 s for the pair; three more pairs run on the VPS itself: 0.67 to 0.81 s per request |
| Static assets, total before compression | 37,961 bytes (budget 300 KB) | same |
| Static assets fetched (`/`, `app.js`, `styles.css`, `favicon.svg`) | 84 ms | 512 ms (first request includes the TLS handshake); served gzip-compressed |
| Page load (`load` event), empty cache | not measured (no browser in the measuring session) | 596 ms (DevTools Network tab, private window) |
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

Live, per sample (all PASSED; requests paced to stay under the 10-per-minute verify limit):

| Sample | Translate | Verify 50 runs | Verify 100 runs |
|---|---|---|---|
| compound-interest | 52 ms | 0.7 s | 0.8 s |
| grade-calculator | 70 ms | 0.5 s | 0.8 s |
| payroll | 66 ms | 0.5 s | 0.8 s |
| savings-goal | 50 ms | 0.5 s | 0.7 s |
| simple-interest | 47 ms | 0.5 s | 0.7 s |
| tax-calculator | 98 ms | 0.6 s | 0.7 s |

Live checks: both smoke-test scripts pass; HTTP redirects to HTTPS (308); the CSP, `nosniff` and
`no-referrer` headers are present; a 70 KB request body gets 413 from Caddy; `CALL "SYSTEM"` sent to
`/api/verify` gets 422 naming the `CALL` statement at line 4.
