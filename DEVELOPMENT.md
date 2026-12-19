# Developing the Matter Tag Provider

How to build, test, deploy and release the module, and how it works inside. For installing and using
it, see the [README](README.md).

## Prerequisites

- **JDK 25.** Both Java modules compile for Java 25, and the release workflow builds with Temurin 25.
- **Maven 3.** The build runs from the root `pom.xml`.
- **The Ignition SDK Maven repository.** The SDK artifacts (`ignition-common`, `gateway-api`),
  `ignition-maven-plugin` and the module signer come from Inductive Automation's Nexus at
  `https://nexus.inductiveautomation.com/repository/`. The root POM already lists the releases,
  beta, snapshots and thirdparty repositories, so the build needs network access to Nexus but no extra
  setup.
- **A Matter server** to test against. See [A local test server](#a-local-test-server).

## Modules

A Maven multi-module project:

| Module | Contents |
| --- | --- |
| `matter-client` | A standalone WebSocket client for the Matter server API: `com.kyvislabs.matter:java-matter-client`, package `com.kyvislabs.matter.client`. Depends only on Java-WebSocket, Gson and SLF4J, with no Ignition dependencies, so it can be developed and tested on its own. |
| `matter-tag-provider-gateway` | The gateway runtime, in `com.matter.ignition.gateway`: module hook, extension point, settings, tag provider, scripting functions and licensing. Depends on the Ignition SDK (provided scope) and `matter-client`. |
| `matter-tag-provider-build` | Packaging only, with no source. `ignition-maven-plugin` assembles the `.modl` from the gateway module, plus `license.html` and `doc/index.html`. It also holds the signing profile. |

## Building

```bash
# Unsigned and signed .modl (signed when a key is available); extra args go to mvn
./scripts/build.sh
./scripts/build.sh -DskipTests

# Or plain Maven: unsigned only
mvn -B -q package
mvn -B -q package -DskipTests
```

The output is in `matter-tag-provider-build/target/`:

| File | When |
| --- | --- |
| `Matter-Tag-Provider-unsigned.modl` | Every build |
| `Matter-Tag-Provider.modl` | Only when the build signs |

### Signing

`scripts/build.sh` signs when it finds a key. It looks in `$SIGNING_DIR`, which needs:

| File | Contents |
| --- | --- |
| `module-signing.pfx` | PKCS#12 keystore with the key under the alias `kyvis-module-signing` |
| `module-signing.crt` | The certificate chain, PEM |
| `module-signing.password` | The keystore and key password, on one line |

If the directory has no `module-signing.pfx`, the script says so and builds unsigned only. (Without
`SIGNING_DIR` it falls back to a default directory for the maintainer's machine.)

The script reads the password into the `SIGNING_PASSWORD` environment variable and passes
`-Dsigning.dir=<dir>` to Maven. That property turns on the `sign` profile in
`matter-tag-provider-build/pom.xml`, which fetches Inductive Automation's `module-signer` and signs
the unsigned `.modl`. To sign with plain Maven, set both yourself:

```bash
SIGNING_PASSWORD="$(cat "$SIGNING_DIR/module-signing.password")" \
  mvn -B -q package -Dsigning.dir="$SIGNING_DIR"
```

Keep the key files out of the repository, and never print, log or commit the password. Pass it only
through `SIGNING_PASSWORD`, never on the command line.

## Running the tests

```bash
mvn test                                          # everything
mvn -pl matter-client test                        # the client only
mvn -pl matter-tag-provider-gateway -am test      # the gateway module, building the client first
mvn -pl matter-tag-provider-gateway -am test -Dtest=LicenseGateTest -Dsurefire.failIfNoSpecifiedTests=false
```

`mvn package` runs them too, unless you pass `-DskipTests`.

| Test | Covers |
| --- | --- |
| `matter-client/.../MatterClientTest` | JSON parsing of server messages, unsigned 64-bit node and fabric IDs, error mapping, write status checks |
| `matter-tag-provider-gateway/.../LicenseGateTest` | Which license states let the module run, with and without Maker Edition |

The client's test sources also have two manual harnesses with `main` methods, which JUnit doesn't
run:

- `Probe <ws-url> [seconds]` connects to a server, prints the handshake and the node list, then
  streams events. It works against both servers.
- `TestConnection <host:port>` watches one door sensor attribute. It's an early example.

### A local test server

```bash
docker run -d --name matterjs-test -p 5580:5580 -v matterjs-test-data:/data \
  ghcr.io/matter-js/matterjs-server:stable --storage-path /data --fabricid 1
```

`--fabricid 1` gives a fixed fabric ID; without it matterjs-server picks a random one. To get a
realistic node with a 64-bit ID without real hardware, take a node from any server and send it to
the `import_test_node` command as `{"data": {"node": <node>}}`. matterjs-server gives test nodes IDs
from `0xFFFF_FFFE_0000_0000` up.

## Deploying to a gateway

For a signed build, install `Matter-Tag-Provider.modl` from the gateway's Modules page.

An unsigned build needs `-Dignition.allowunsignedmodules=true` in `data/ignition.conf` and a full
gateway restart.

### The external modules folder

A gateway with an external modules folder (common in Docker) loads modules from there at startup.
Replacing a `.modl` under the same name and restarting the gateway upgrades it.

A new module id also needs an entry in the gateway's `data/modules.json`, or the gateway silently
ignores the file. Edit the file while the gateway is stopped:

```json
{
  "filename": "/modules/Matter-Tag-Provider.modl",
  "onStartup": "enabled",
  "certFingerprint": "<SHA-1 of the signing certificate, lower-case hex without colons; \"\" when unsigned>",
  "licenseAgreementHash": <CRC32 of license.html inside the .modl>
}
```

`filename` is the path as the gateway sees it. Compute the two values from your files:

```bash
# certFingerprint
openssl x509 -in "$SIGNING_DIR/module-signing.crt" -noout -fingerprint -sha1 | cut -d= -f2 | tr -d : | tr A-F a-f

# licenseAgreementHash
python3 -c "import zipfile,sys;print(zipfile.ZipFile(sys.argv[1]).getinfo('license.html').CRC)" \
  matter-tag-provider-build/target/Matter-Tag-Provider.modl
```

Changing `license.html` changes the hash, so update the entry when you do.

## Version stamps

The module version is `<module-base-version>.<yyyyMMddHH>`, set in the root `pom.xml`:

- `module-base-version` is the release version, such as `2027.2.0` (on `main`) or `8.3.0` (on `8.3`).
- The build timestamp is `yyyyMMddHH`, and must stay that way. Ignition parses every version segment
  as an `int`, so a minute stamp such as `202610110745` overflows, and the module fails to load with
  "Exception parsing module.xml".

Two builds in the same hour therefore have the same version. Bump `module-base-version` when a
gateway needs to tell two redeploys apart.

## Releasing

Two Ignition lines are maintained in parallel on separate branches and version tracks:

| Branch | Ignition target | JDK | Version / tags | Scripting namespace |
| --- | --- | --- | --- | --- |
| `main` | 2027.2+ (`2027.2.0-beta4` SDK) | 25 | `2027.2.x.yyyyMMddHH` (`v2027.2.x`) | `system.matter.legacy.*` |
| `8.3` | 8.3.9+ (`8.3.9` SDK) | 17 | `8.3.x.yyyyMMddHH` (`v8.3.x`) | `system.matter.*` |

1. On the target branch (`main` for 2027.2, `8.3` for 8.3), push a tag matching that branch's
   Ignition line:

   ```bash
   # Ignition 2027.2 release (from main)
   git tag v2027.2.0
   git push origin v2027.2.0

   # Ignition 8.3 release (from 8.3)
   git tag v8.3.0
   git push origin v8.3.0
   ```

2. `.github/workflows/release.yml` then:
   - rejects a tag that isn't `vX.Y.Z`;
   - builds and tests with `-Dmodule-base-version=X.Y.Z`, before any key is on the runner;
   - writes the key from the `MATTER_SIGNING_PFX_BASE64` and `MATTER_SIGNING_PASSWORD` secrets of
     the `release` environment, builds the signed module with `scripts/build.sh`, and deletes the
     key;
   - checks that the `.modl` contains `signatures.properties`, that its version is
     `X.Y.Z.yyyyMMddHH`, and that `X.Y` matches `<requiredignitionversion>` in `module.xml`;
   - publishes a GitHub release titled `vX.Y.Z.yyyyMMddHH` with
     `Matter-Tag-Provider-X.Y.Z.yyyyMMddHH.modl`, `SHA256SUMS` and generated notes.
     While `pom.xml` targets a pre-release SDK (`-alpha`/`-beta`/`-rc`), the release is marked as a
     GitHub prerelease so the latest `8.3` release stays `Latest` until 2027.2 is GA.

The tag sets the version, so a release doesn't need a commit that edits `module-base-version`.

## Architecture

### Classes

| Class | Role |
| --- | --- |
| `MatterTagProviderGatewayHook` | Module hook. Registers the extension point, the resource bundles and `system.matter.legacy`, and applies the license. Not free, Maker compatible. |
| `MatterTagProviderExtensionPoint` | Tag provider type `MatterServer`. Creates a `MatterTagProvider` per configured provider and validates the URL (`ws://` or `wss://`). |
| `MatterTagProviderSettings` | Settings record: server URL, Wi-Fi SSID, Wi-Fi password and Thread dataset. Rendered as the gateway form. |
| `MatterTagProvider` | The `GatewayTagProvider`. Owns the client, the in-memory tag tree, events, writes and command tags. |
| `MatterProviderRegistry` | Running providers by name, so script functions can reach a live client. |
| `MatterScriptModule` | `system.matter.legacy.*`. |
| `LicenseGate` | Decides whether the module may run, and holds the current answer for providers. |
| `MatterNames` | Names for device types, clusters and attributes; the cluster allowlist; the promoted, `DeviceInfo/` and `Battery/` attributes. |
| `MatterStructs` | Attribute types, struct fields and units, generated from the matter.js model. Don't edit it by hand. |

### The client

`MatterClient` sends commands over one WebSocket and matches replies to requests by message id. The
handshake is a `ServerInfoMessage`. The client speaks schema 11 and refuses a server whose schema is
below 11 or whose minimum supported schema is above it. `startListening` returns every node and
subscribes to events.

All JSON goes through `MatterJson.gson()`. Matter node and fabric IDs are unsigned 64-bit and arrive
as unquoted JSON numbers; stock Gson truncates them silently in an `int` field and throws in a `long`
field. So:

- node IDs are `long` bit patterns, rendered with `Long.toUnsignedString` and parsed with
  `Long.parseUnsignedLong`;
- outbound IDs go out as `MatterJson.unsigned(...)`;
- fabric IDs are `BigInteger`.

Never use `new Gson()`, or `getAsLong()` or `getAsInt()` on an identifier.

A device refusing a write isn't a server error: the reply is a normal result listing a status per
path, such as 136 (UNSUPPORTED_WRITE). `MatterClient.checkWriteStatus` turns a non-zero status into
an exception, or a refused write would look like a successful one.

### The provider

Each `MatterTagProvider` keeps its tags in a map of path to `TagNode`, plus a child index for
browsing. On connect it reads the server info, pushes any configured Wi-Fi and Thread credentials
(a failure there only logs a warning), registers the event listener, and builds a node folder for
each node from `startListening`.

Building a node:

1. Each endpoint is named from its Descriptor `DeviceTypeList` (`29/0`), overridden by the
   endpoint's own `NodeLabel` (`40/5` or `57/5`) where it has one. Duplicate names get `_2`, `_3`.
2. Each `endpoint/cluster/attribute` path gets a readable path, kept in two maps per node
   (`numericToReadable`, `readableToNumeric`) so a write can find the numeric path again.
3. Attributes are placed in order: promoted (`Reachable`), `DeviceInfo/`, `Battery/`; then global
   attributes, other attributes on infrastructure endpoints (RootNode, Aggregator) and clusters off
   the allowlist are skipped; the rest go under `Nodes/`. On an infrastructure endpoint the
   promoted, device info and battery tags sit at the node root, otherwise in the endpoint folder.
4. When `MatterStructs` knows an attribute's type, structs and lists expand into child tags and the
   unit in the type name drives conversion (`-mV`, `-mWh`, `percent100ths`, `epoch-s`). Matter epochs
   start at 2000-01-01. `unitOverride` covers units the model doesn't encode, such as frequency in
   mHz.

The node folder name comes from `NodeLabel`, and a label change renames the folder live. `Raw Data/`
is built from the cached attributes when `ShowRawData` is set.

Events handled: `NODE_ADDED`, `NODE_UPDATED`, `NODE_REMOVED`, `ATTRIBUTE_UPDATED`,
`SERVER_SHUTDOWN`, `SERVER_INFO_UPDATED`. Unknown event types are logged and ignored, because
matterjs-server sends events python-matter-server doesn't.

A maintenance task (`MatterMaintain-<name>`) runs every 10 seconds and reconnects a dropped
connection. The client timeout is 30 seconds.

Writes (`writeAsync`) go through `handleAttributeWrite`: root `Commands/`, then `ShowRawData`, node
`Commands/`, then exactly `<node>/Nodes|Raw Data/<endpoint>/<cluster>/<attribute>`. Anything else is
read-only and returns Bad. A write to OnOff (`6/0`) sends the On or Off command instead, because the
attribute is read-only in Matter. Command tags run on the execution manager, since commissioning can
block for the whole client timeout, and report to `Commands/Last*`.

`getTagConfigsAsync` returns nested models so tag export works. Two details matter: children go in
with `addChild` rather than as siblings, and the result list must never contain a null, because the
exporter dereferences every element. Saving and removing tag configs return Bad.

### The registry and scripting

Providers are created by the extension point, not the hook, so `MatterProviderRegistry` is the only
way from a script function to a live provider. A provider registers in `startup` and unregisters in
`shutdown`. `require(name)` throws with the list of running providers, since the usual cause is a
typo.

`MatterScriptModule` takes and returns node IDs as decimal strings and accepts any number too. It's
registered in `initializeScriptManager`, which is gateway scope only. Vision and Designer would need
an RPC implementation on the hook.

## Licensing internals

`LicenseGate.allows(state)` is true on Maker Edition, or when the license mode is `Activated` or
`Free`, or `Trial` and not expired. `Invalid`, an expired trial, or no state is false.

- The hook calls `applyLicense` from `startup` and from `notifyLicenseStateChanged`. It sets
  `LicenseGate.setLicensed(allowed)` first, then calls `licenseChanged(allowed)` on every provider in
  the registry.
- A provider's `startup` registers it in the registry before reading `LicenseGate.licensed()`. Since
  the hook sets the flag before walking the registry, a license change between the two still reaches
  the provider one way or the other.
- A provider can start before the hook has checked the license. `LicenseGate.evaluated()` is false
  until then, so the provider waits quietly rather than reporting "not licensed", and the hook's
  first `applyLicense` starts it.
- Pausing closes the client (first any client an in-flight connect holds), marks every device tag
  `Bad_NotConnected` with its last value, and sets `Server/LastError` to `LicenseGate.STOPPED`.
  `Server/` and `Commands/` tags stay Good, so the reason stays readable. The tree stays in place.
- Resuming connects again on the execution manager, off the hook's thread, because connecting can
  block for the client timeout.
- License state changes use a separate `licenseLock`, not `this`: `connect()` holds `this` for up to
  the client timeout, and a license change must not wait behind it.
- While paused, `writeAsync` returns Bad with the `STOPPED` message, and `requireClient()` throws it,
  so every `system.matter.legacy.*` call fails.
- Module shutdown calls `LicenseGate.reset()`, back to "not evaluated".

`LicenseState` is sealed in SDK 8.3.9, so tests use the SDK's own state classes
(`ActivatedLicenseState`, `TrialLicenseState`, `FreeLicenseState.getSharedInstance()`,
`InvalidLicenseState`) rather than stubs.

## Ignition 8.3 traps

- **Every settings field needs an explicit `@FormField`.** On 8.3.10 the config form uppercases each
  field's type to choose a widget, so a field without one throws in the browser (`Cannot read
  properties of undefined (reading 'toUpperCase')`) and the **Create Tag Provider** form doesn't
  render. Nothing is logged on the gateway. 8.3.9 tolerated it.
- **Secret settings must be `SecretConfig` with `FormFieldType.SECRET`.** A credential typed `String`
  makes the gateway refuse the settings schema at startup.
- **Version stamps must stay `yyyyMMddHH`.** See [Version stamps](#version-stamps).
- **The provider type needs its resource bundle.** The provider list shows
  `TagProviderTypes.<typeId>.Display` and `.Description`. Without the `TagProviderTypes` bundle the
  gateway shows the raw key. The settings form labels come from the `MatterTagProviderSettings`
  bundle.
- **The tag count needs a `tags` property.** The provider list reads it from `getStatusInformation`,
  or shows "Not Available".
- **Tag export needs nested, non-null config models.** See [The provider](#the-provider).
- **Unsigned modules need a full restart.** `-Dignition.allowunsignedmodules=true` only takes effect
  when the gateway restarts; reloading the module isn't enough.
- **The SDK targets Ignition 2027.2.** `ignition-sdk-version` pins the SDK artifact version
  (`2027.2.0-beta4`) while `ignition-platform-version` sets `requiredIgnitionVersion` (`2027.2.0`).
