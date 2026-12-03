# agent-coordination-tickets

Channel programs for passing one file from one agent to the next.

| | |
|--|--|
| **Upstream** | `davidelang/agent-coordination-tickets` @ `dc9459eb0ece2f9dbe5e920be37ec7ef8ab6ef91` (branch `master`) |
| **Profile** | Source plus one build step: `go build` of `src/go/channel` (static, stdlib only, reproducible); the result is committed as `artifact/channel` (sha256 in libpin.toml). |
| **Host clone** | `/home/dlang/git/agent-coordination-tickets` |

Agents and canon's `orch/dispatch` run only the committed `artifact/channel`, through its links
`artifact/channel-setup`, `-arm`, `-send`, `-ping`, `-status`, `-rebind`, `-claim`, `-claimed`, `-parse`, `-allow`,
`-wait`, `-drop` and `-answer-ping`, from the repo root; they never need `src/`. To join a channel an agent runs
`artifact/channel-arm <node> --whatineedtoknow` (the `/channel` skill; `/channel <diag> <node>` still passes the plan)
and follows its output. After `/new`, `/channel rebind` runs `artifact/channel-rebind`.
`src/bin/channel` (POSIX sh) and `src/bin/channel.py` are alternative implementations of the same tool, kept in
step by the connector's tests; agents do not run them. Consumers do not rerun the connector's tests when bumping this pin.

Bumping the pin (maintainers): `./third_party/fetch-deps rw|ro agent-coordination-tickets` gives a `src/` checkout;
build with `./third_party/fetch-deps build agent-coordination-tickets`, then commit `artifact/channel`, `git_sha`
and the artifact `sha256` together. `fetch-deps build --record agent-coordination-tickets` writes the new
artifact `sha256` into libpin.toml (old -> new printed); `fetch-deps upgrade NAME --ref REF` does the same
together with `git_sha`/`git_describe`.

The dispatcher is not part of this pin (upstream removed it at dc9459e: it was policy). Canon's
`orch/dispatch/dispatch` is the dispatcher; it uses the channel modes above. A new channel mode upstream needs a
matching `artifact/channel-<mode>` symlink here.
