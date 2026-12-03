# Running the demo

Two organizations, Northgate and Lakeside, each with its own OpenBoxes, MySQL and DSM account (a `dsm-app-host`), on one
machine, plugged into DSM's beta network: the storage fleet the wallets ship configured for. No storage node runs here.

| Who | Browse | Database port | DSM ingress | DSM relay |
| --- | --- | --- | --- | --- |
| Northgate (organization A) | http://a.localhost:8081/openboxes/ | 33061 | 8781 | 8791 |
| Lakeside (organization B) | http://b.localhost:8082/openboxes/ | 33062 | 8782 | 8792 |

Use these hostnames. Cookies are not separated by port, so sign-ins on plain `localhost` overwrite each other.

The people are Marcus Hale (owns Northgate; his wallet also stands in as the product registry), Priya Nair (Northgate's
warehouse manager), Dev Okafor (a driver: a wallet only) and Amara Osei (owns Lakeside). RECORDING.md has the story and
NARRATION.md what is said over it.

## What it needs

- DSM checked out beside this checkout as `../dsm-main` (or named by `DSM_CHECKOUT`), at the revision in
  `src/main/proto/DSM_REVISION`, with its host built: `cargo build --release --locked -p dsm-app-host` there (or
  `DSM_BIN` naming where it is), with rustup's `cargo`, which reads DSM's `rust-toolchain.toml` (Homebrew's does not,
  and its older compiler fails on the release's leanVM crates). The hosts and the wallets they connect to must be built
  from the same DSM code.
- JDK 8 (`JAVA_HOME`), Docker, and this application built: `./gradlew war bootRepackage`. `setup.py` rebuilds it on
  every run, without the front-end bundle, so build it in full once first.
- `DSM_REVISION` is DSM's release
  [v0.1.1-beta.5](https://github.com/deterministicstatemachine/dsm/releases/tag/v0.1.1-beta.5) (`38500b80a`,
  2026-11-26). The vendored `src/main/proto/dsm_app.proto` is that release's, and `fleet/dsm_env_config.toml` is a copy
  of its `dsm_client/frontend/public/dsm_env_config.toml`: the beta fleet, each member with its own CA, as reprovisioned
  on 2026-11-16 UTC (node schema 4, release 0.1.1-beta.5). Accounts and objects made on the fleet before then are gone.
  Refresh the copy whenever DSM repins the fleet. `DSM_ENV_CONFIG` makes `network.sh` read another fleet file instead
  of the copy.
- How far this application is checked against v0.1.1-beta.5 (2026-12-03, JDK 8): it and its tests compile on the
  release's wire (what changed in the `.proto` since `e3f9b3fcd` is additive for every message this application
  uses), and the unit specs pass: 15 specs, 264 tests, 0 failures (the DSM, User, Receipt and CycleCount specs).
  `dsm/fleet` builds against the release, and it came up with a release `dsm-app-host` that created its account on
  it. Not yet run against the release: the integration spec `DsmCustodyShipmentSpec` (it needs Docker, which was not
  answering), the demo itself (`setup.py`, `walk.py`) on the beta fleet, and the phones.

## With phones

Four phones with the DSM wallet, connected over adb, as RECORDING.md says. The objects Marcus's wallet issued for the
phone run (the `AMX`, `ORS`, `SEATS` and `CUSTODY` anchors in `setup.py`) were issued before the reprovisioning: issue
them again in his wallet (`wallet_token.sh`) and put the new anchors there first. The two relays listen on this
machine's LAN address (`en0`'s, or `LAN_ADDRESS`) so the phones can reach them.

```bash
python3 dsm/demo/setup.py
```

## Without phones

The four people's wallets are terminal wallets: each a `dsm-app-host` of its own on the same network, which is what
DSM's `make dev-wallet` and `make dev-wallet2` run (two wallets; the story needs four, so `network.sh` runs four the same way), answered
through DSM's own Python client (`terminal_wallet.py`). Each person's browser is a desktop Chrome of their own
(`browser.py`; `CHROME_BIN`, by default the macOS Google Chrome app). Marcus's wallet issues the run's objects itself.
Nothing touches adb. The four wallets' hosts take ingress ports 8801 to 8804 and relays 8811 to 8814, all on 127.0.0.1.

It needs Python 3.10 or later (DSM's Python client does) and the `protobuf` package. At v0.1.1-beta.5 the client's
generated module is committed in DSM, made for protobuf 5.29, and the client asks for `protobuf>=5.29,<6`, so no
`protoc` step is needed (at an older DSM revision, generate it with `protoc` first and install a `protobuf` no older
than that `protoc`).

```bash
python3 -m venv /tmp/dsm-demo && /tmp/dsm-demo/bin/pip install 'protobuf>=5.29,<6'
DSM_DEMO_CONTAINERS=openboxes-demo-terminal /tmp/dsm-demo/bin/python dsm/demo/walk.py
```

`walk.py` resets (`setup.py`), then walks all thirteen beats, the browser steps included, and stops at the first check
that fails. Screens a reader should see are saved to `dsm/demo/run/shots/`. `walk.py beats` walks them again on the
run already made; `walk.py 6 7` walks only those.

What a run without phones leaves untested: the wallet's own screens on Android and iOS, Chrome on a phone (the door
screen is the same page, at desktop width), and the phones' key storage. The people's approvals are the same routes the
phones call (`connect.preview`, `connect.approve`, `connect.sync`, `connect.pending`, `connect.respond`,
`escrow.adjudicate`), made from the terminal.

## Starting over

Run `setup.py` (or `walk.py`) again. The old run is moved aside as `dsm/demo/run-before-<time>`, with its two databases
renamed beside it; two old runs are kept. Only this checkout's processes are stopped: the ones that name this demo's
directory. `DSM_DEMO_CONTAINERS` names the databases (default `openboxes-demo`), so a run never touches another
checkout's.
