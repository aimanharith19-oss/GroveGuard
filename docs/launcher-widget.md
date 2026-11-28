# Groveguard stats for Grove Launcher's widget

Provider `org.grove.guard.status` (only Grove Launcher, checked by package + signing certificate, may read it).
Register a ContentObserver on `content://org.grove.guard.status/status` — it fires (at most every ~5 s) when counters change.

## `content://org.grove.guard.status/stats` — one row
| column | meaning |
|---|---|
| dns_on | 1 if the DNS filter (local VPN) is running |
| dns_queries_today / dns_blocked_today | lookups checked / blocked today |
| dns_blocked_pct | blocked share today, 0..100 (one decimal) |
| dns_queries_total / dns_blocked_total | since counting started |
| fw_on | 1 if the firewall is active |
| fw_apps_blocked | apps cut off from the internet right now |
| fw_apps | their names, first four, comma-separated |
| top1_name, top1_today, top1_total … top4_* | the 4 block lists that blocked the most (ranked by today; all time if nothing today) |

## `content://org.grove.guard.status/top` — rows `name, today, total` (up to 10, most first)
## `content://org.grove.guard.status/fw_apps` — rows `pkg, name, locked` (locked = Reddit / manga readers, always blocked)

Tap target: open `org.grove.guard/.MainActivity` with int extra `tab` = 12 (DNS protection), 1 (Firewall) or 16 (block lists).
