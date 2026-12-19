# Matter Tag Provider for Ignition

An [Ignition](https://inductiveautomation.com/) module from Kyvis Labs that connects to a Matter
server over WebSocket and shows your Matter devices as tags in a tag provider. You can read device
values, write attributes, switch devices, and commission new devices from Ignition.

This is the user manual. To build or change the module, see [DEVELOPMENT.md](DEVELOPMENT.md).

## What it does

- Builds a tag tree from the Matter server's live node data, with readable endpoint, cluster and
  attribute names instead of numeric IDs.
- Updates tags as devices report changes. Writes to attribute tags go back to the device.
- Converts Matter units to engineering units (millivolts to volts, milliwatt-hours to watt-hours,
  Matter timestamps to dates) and expands struct and list attributes into separate tags.
- Shows the connection state under `Server/` and reconnects on its own. It checks the connection
  every 10 seconds.
- Commissions and manages devices through command tags and `system.matter.legacy.*` gateway scripting
  functions.

One tag provider connects to one Matter server. You can create several providers on one gateway.

## Requirements

| Requirement | Details |
| --- | --- |
| Ignition | 2027.2.0 or later (`main` / `v0.3.x`, scripting under `system.matter.legacy.*`) or 8.3.9+ (`8.3` branch / `v0.2.x`, scripting under `system.matter.*`): Standard, Edge, Cloud or Maker Edition |
| Matter server | [matterjs-server](https://github.com/matter-js/matterjs-server) (recommended), the matter.js controller from the Open Home Foundation: Matter 1.6, WebSocket schema 13 |
| | or [python-matter-server](https://github.com/matter-js/python-matter-server), the older server whose WebSocket API matterjs-server reimplements |
| Network | The gateway must reach the server's WebSocket port (5580 by default) |

The module speaks WebSocket schema 11. It won't connect to a server older than schema 11 or one that
no longer supports it, and `Server/LastError` says why.

The Matter server does the Matter networking: Wi-Fi, Thread, and Bluetooth for commissioning. The
module only talks to the server.

## Licensing

| Edition | License |
| --- | --- |
| Maker | Free; no license needed |
| Standard, Edge, Cloud | Needs a module license. Without one, it runs during the gateway's trial. |

When the trial expires or the license is invalid, every Matter provider disconnects:

- Device tags keep their last value but go `Bad_NotConnected`.
- `Server/LastError` says the module is not licensed.
- Tag writes fail, and the `system.matter.legacy.*` functions that talk to a server raise an error.
- `Server/` and `Commands/` tags stay readable, so you can see why.

Activate a license or reset the trial and the providers reconnect on their own. You don't need to
restart the gateway.

## Installing

1. Download the `.modl` matching your Ignition version (`Matter-Tag-Provider-Ignition2027.2-*.modl`
   for Ignition 2027.2+, or `Matter-Tag-Provider-Ignition8.3-*.modl` / `v0.2.x` for Ignition 8.3)
   from the [releases page](https://github.com/Kyvis-Labs/ignition-matter-module/releases). You can
   check it against the release's `SHA256SUMS`.
2. Install it from the Modules page of the gateway web UI.
3. Accept the license and trust the Kyvis Labs signing certificate when the gateway asks.

Release builds are signed. A build you made yourself without the signing key is unsigned. The
gateway loads it only with `-Dignition.allowunsignedmodules=true` in `data/ignition.conf` (Java
Additional Parameters), after a full gateway restart. Reloading the module isn't enough.

To upgrade, install the new `.modl` over the old one.

## Creating a tag provider

1. In the gateway web UI, open the list of realtime tag providers and create a new one.
2. Choose the type **Matter Server**.
3. Give it a name and fill in the settings below. The provider name is the first argument of every
   `system.matter.legacy.*` function, so pick something short, such as `Matter`.

### Settings

| Setting | Section | Required | Default | What it does |
| --- | --- | --- | --- | --- |
| Server URL | Connection | Yes | `ws://localhost:5580/ws` | WebSocket URL of the Matter server. Must start with `ws://` or `wss://`, for example `ws://192.168.1.100:5580/ws`. |
| Wi-Fi SSID | Commissioning | No | | Wi-Fi network for new Wi-Fi devices. Sent to the server on every connect, for Bluetooth commissioning. |
| Wi-Fi Password | Commissioning | No | | Password for that network. Stored encrypted, inline or as a reference to a secret provider. |
| Thread Dataset | Commissioning | No | | Hex-encoded Thread operational dataset, for commissioning Thread devices. Stored encrypted. See [Thread devices](#thread-devices). |

You only need the commissioning settings to add devices over Bluetooth. Leave them empty if you only
want to monitor devices the server already has. If the server rejects them, the provider logs a
warning and connects anyway.

## Commissioning devices

Commissioning adds a device to the Matter server's fabric. When it finishes, the device appears in
the tag tree. You can commission from command tags or from a script.

### With command tags

1. Write the device's pairing code to `Commands/CommissionCode`: the 11-digit manual code or the QR
   code payload (`MT:...`).
2. Write `true` to `Commands/Commission`.
3. Watch `Commands/LastResult` (for example `Commissioned node 5`) or `Commands/LastError`.

To find devices that are ready to pair, write `true` to `Commands/Discover`. `Commands/LastResult`
lists them as JSON.

### With a script

```python
nodeId = system.matter.legacy.commissionWithCode("Matter", "3497-011-2332")
print "Added node", nodeId
```

For a device that's already on your IP network, pass `True` as a third argument to skip Bluetooth,
or use `commissionOnNetwork` with its setup PIN.

The provider waits up to 30 seconds for the server to answer. If commissioning times out, check
whether the node appeared before you try again.

### Sharing a device with another ecosystem

To let another controller such as Apple Home, Google Home or Home Assistant use a device Ignition
already has, open a commissioning window on it. Either:

- write `true` to `<node>/Commands/OpenCommissioningWindow`, and read the codes from
  `Commands/LastQRCode` and `Commands/LastManualCode`, or
- call `system.matter.legacy.openCommissioningWindow("Matter", nodeId)`, which returns them.

The window stays open for 300 seconds unless you pass another length to the script function.

### Thread devices

matterjs-server can't commission Thread devices directly yet; its README says matter.js needs a
network name it isn't given. Pair the device in another ecosystem first, use that app's "share
device" flow to get a pairing code, and commission with that code as above.

### Removing a device

Removing a node takes it off the fabric. The device stops answering and has to be commissioned again
to come back, so there's deliberately no command tag for it. Use the script:

```python
system.matter.legacy.removeNode("Matter", "5")
```

## The tag tree

```
[Matter]
  Server/                  connection state
  Commands/                provider-wide commands and their results
  Kitchen Plug/            one folder per node
    Available
    Reachable
    ShowRawData
    Commands/
    DeviceInfo/
    Battery/               battery-powered devices only
    Nodes/
      OnOffPlugInUnit/     one folder per endpoint
        OnOff/             one folder per cluster
          OnOff            one tag per attribute
    Raw Data/              only while ShowRawData is true
```

### Server/

All read-only.

| Tag | Type | Meaning |
| --- | --- | --- |
| `Connected` | Boolean | True while connected to the Matter server |
| `URL` | String | The configured server URL |
| `FabricId` | String | The server's fabric ID |
| `SDKVersion` | String | The server's Matter SDK version |
| `SchemaVersion` | Integer | The server's WebSocket schema version |
| `NodeCount` | Integer | Number of nodes in the tree |
| `LastError` | String | Why the last connection failed or why the module stopped; empty when all is well |
| `LastConnectedTime`, `LastDisconnectedTime` | String | ISO-8601 timestamps |
| `ConnectionAttempts` | Long | Connection attempts since the provider started |
| `EventsReceived`, `LastEventTime` | Long, String | Events received from the server, and when the last one arrived |
| `AttributeWritesSent` | Long | Attribute writes sent to devices |

### Commands/

Command tags are write-to-trigger. Writing `true`, `1` or `"true"` runs the command, and the tag
still reads `false` afterwards. Commands run in the background and report to the result tags.

| Tag | Type | Action |
| --- | --- | --- |
| `CommissionCode` | String | Holds the pairing code for `Commission`. Write it first. |
| `Commission` | Boolean | Commissions the device with the code in `CommissionCode` |
| `Discover` | Boolean | Lists devices that are ready to commission |
| `Refresh` | Boolean | Fetches every node from the server again and rebuilds the tree |
| `LastCommand` | String | The last command run, such as `Node 5 Ping` |
| `LastResult` | String | Its result; empty if it failed |
| `LastError` | String | Its error; empty if it succeeded |
| `LastQRCode`, `LastManualCode` | String | Codes from the last `OpenCommissioningWindow` |

Each node folder has its own `Commands/` folder. These also report to the provider-wide
`Commands/Last*` tags.

| Tag | Action |
| --- | --- |
| `OpenCommissioningWindow` | Opens a 300-second window so another ecosystem can pair the device |
| `Interview` | Has the server interview the node again, to pick up new endpoints or attributes |
| `Ping` | Pings the node's IP addresses; the result shows which answered |
| `CheckUpdate` | Checks whether a firmware update is available |

### Node folders

A node's folder is named from its `NodeLabel` attribute (Basic Information cluster). Without a label
it's `Node <id>`, such as `Node 5`. A `/` in the label becomes `_`. If two nodes share a label, or a
label is `Server` or `Commands`, the module appends ` (Node <id>)` to keep the names apart.

When a node's label changes, its folder is renamed straight away, and anything bound to the old path
stops working. Re-commissioning a device resets `NodeLabel` to the factory default, so give devices a
stable label, and set it again after re-commissioning. See
[How do I give a device a stable name?](#how-do-i-give-a-device-a-stable-name)

| Tag | Writable | Meaning |
| --- | --- | --- |
| `Available` | No | Whether the server can currently reach the node |
| `Reachable` | No | The device's own Reachable attribute |
| `ShowRawData` | Yes | Write `true` to add the `Raw Data/` folder, `false` to remove it |
| `DeviceInfo/` | No | `VendorName`, `ProductName`, `HardwareVersionString`, `SoftwareVersionString`, `ManufacturingDate`, `PartNumber`, `SerialNumber`, `UniqueID`, as far as the device reports them |
| `Battery/` | No | `Status`, `Description`, `Voltage` (volts), `PercentRemaining` (0 to 100), `ChargeLevel`, `ReplacementNeeded`, `Replaceability`, `ReplacementDescription` |

On a bridge, each bridged device's `Reachable`, `DeviceInfo/` and `Battery/` are in its own endpoint
folder under `Nodes/`.

### Endpoints, clusters and attributes

Under `Nodes/`, each endpoint has a folder named after its device type, such as `TemperatureSensor`
or `OnOffPlugInUnit`. If a node has two endpoints of the same type, the second is `<type>_2`, and so
on. A bridged device's endpoint uses that device's own `NodeLabel` instead. A device type the module
doesn't know appears as `DeviceType_<id>`.

Each endpoint holds cluster folders, and each cluster holds attribute tags, for example
`Kitchen Sensor/Nodes/TemperatureSensor/TemperatureMeasurement/MeasuredValue`.

`Nodes/` shows only the clusters that are useful for control and monitoring:

| Area | Clusters |
| --- | --- |
| Switching and lighting | OnOff, LevelControl, ColorControl, Switch, ModeSelect |
| Sensors | TemperatureMeasurement, RelativeHumidityMeasurement, PressureMeasurement, FlowMeasurement, IlluminanceMeasurement, OccupancySensing, BooleanState, BooleanStateConfiguration |
| HVAC and pumps | Thermostat, PumpConfigurationAndControl |
| Access | DoorLock, WindowCovering |
| Energy | ElectricalPowerMeasurement, ElectricalEnergyMeasurement |

It leaves out the global attributes every cluster has, such as `FeatureMap` and `AttributeList`, and
a sensor's accuracy and range metadata. `Raw Data/` has every cluster and attribute while
`ShowRawData` is true. Clusters and attributes the module has no name for appear there as
`Cluster_<id>` and `Attr_<id>`.

Values in `Nodes/` are converted:

| Matter value | Tag value |
| --- | --- |
| mV, mA, mW, mVA, mVAR, mWh, mVAh, mVARh, mHz | V, A, W, VA, VAR, Wh, VAh, VARh, Hz |
| Hundredths of a percent | Percent |
| Matter timestamps (seconds or microseconds since 2000-01-01) | DateTime |
| Struct | A folder with one tag per field, such as `CumulativeEnergyImported/Energy` |
| List | A folder with tags `0`, `1`, `2` and so on |

Other values keep their Matter units. For example, `TemperatureMeasurement/MeasuredValue` is in
hundredths of a degree Celsius, so 2150 means 21.5 °C. `Raw Data/` values aren't converted, and
structs and lists there are JSON strings.

### Writing to devices

You can write to an attribute tag at `<node>/Nodes/<endpoint>/<cluster>/<attribute>`, or at the
same path under `Raw Data/`. The write goes to the device. If the device refuses it, as it does for
read-only attributes, the write fails with Bad quality and the gateway log has the reason.

- Writing `true` or `false` to an `OnOff/OnOff` tag sends the On or Off command, since Matter doesn't
  allow writing that attribute.
- Writes send the value as given, in raw Matter units. Unit conversion applies only to reading.
- Tags inside struct and list folders, and `Available`, `Reachable`, `DeviceInfo/`, `Battery/` and
  `Server/`, are read-only.
- For actions that aren't attribute writes, such as setting a light's level or locking a door, send
  the cluster command with `system.matter.legacy.sendDeviceCommand`.

## Scripting functions

The module adds `system.matter.legacy.*` in gateway scope: Perspective, gateway event scripts and tag event
scripts. The functions aren't available in Vision clients or the Designer script console.

For every function:

- The first argument is the tag provider's name.
- Node IDs are decimal strings, such as `"5"`, and functions return them as strings. Matter node IDs
  are unsigned 64-bit numbers, and some don't fit a Java `long`. An integer also works for small IDs.
- Arguments are positional; keyword arguments aren't supported.
- A function raises an error if no provider has that name (the message lists the running ones), if
  the provider isn't connected, if the module isn't licensed, or if the server reports a failure.

### Providers and nodes

| Function | Returns |
| --- | --- |
| `getProviders()` | List of running Matter provider names |
| `getServerInfo(provider)` | Dict: `fabricId`, `compressedFabricId`, `schemaVersion`, `minSupportedSchemaVersion`, `sdkVersion`, `wifiCredentialsSet`, `threadCredentialsSet`, `bluetoothEnabled` |
| `getNodes(provider)` | List with a dict per node: `nodeId`, `available`, `isBridge`, `dateCommissioned`, `lastInterview`, `interviewVersion`, `attributeCount` |
| `getNode(provider, nodeId)` | One node's dict |
| `getDiagnostics(provider)` | The server's diagnostics dump, as a string |

### Commissioning

| Function | Returns |
| --- | --- |
| `commissionWithCode(provider, code)` | The new node's ID. `code` is a manual pairing code or QR payload. |
| `commissionWithCode(provider, code, networkOnly)` | The same; `networkOnly=True` skips Bluetooth |
| `commissionOnNetwork(provider, setupPinCode)` | The new node's ID, for a device already on the IP network |
| `commissionOnNetwork(provider, setupPinCode, ipAddress)` | The same, at a known address |
| `openCommissioningWindow(provider, nodeId)` | Dict: `setupPinCode`, `setupManualCode`, `setupQrCode`. The window lasts 300 seconds. |
| `openCommissioningWindow(provider, nodeId, timeout)` | The same, with the window's length in seconds |
| `discover(provider)` | List with a dict per device ready to commission: `instanceName`, `hostName`, `deviceName`, `vendorId`, `productId`, `commissioningMode`, `addresses`, `pairingInstruction` |
| `removeNode(provider, nodeId)` | Nothing. Takes the node off the fabric. |
| `setWifiCredentials(provider, ssid, password)` | Nothing. Stores Wi-Fi credentials on the server for commissioning. |
| `setThreadDataset(provider, dataset)` | Nothing. Stores a hex Thread dataset on the server. |
| `setFabricLabel(provider, label)` | Nothing. Sets the fabric label that other ecosystems see for this controller. |

The provider sends the Wi-Fi and Thread credentials from its settings on every connect, so you only
need `setWifiCredentials` and `setThreadDataset` for a one-off change.

### Node operations

| Function | Returns |
| --- | --- |
| `interviewNode(provider, nodeId)` | Nothing. Re-reads the node's structure. |
| `pingNode(provider, nodeId)` | Dict of IP address to `True` or `False` |
| `getNodeIpAddresses(provider, nodeId)` | List of IP addresses |
| `checkNodeUpdate(provider, nodeId)` | Dict: `softwareVersion`, `softwareVersionString`, `updateSource`; empty when the node is up to date |
| `updateNode(provider, nodeId, softwareVersion)` | Nothing. Starts a firmware update to that version, given as a number or a version string. |
| `readAttribute(provider, nodeId, attributePath)` | Dict of numeric path to value. `attributePath` is `endpoint/cluster/attribute`, such as `"1/6/0"`. |
| `writeAttribute(provider, nodeId, attributePath, value)` | Nothing. Writes by numeric path, and fails if the device refuses. |
| `sendDeviceCommand(provider, nodeId, endpointId, clusterId, commandName, payload)` | The device's response as a string, or `None`. `payload` is a dict of command fields; pass `{}` for none. |

### Examples

List the nodes that are offline:

```python
for node in system.matter.legacy.getNodes("Matter"):
    if not node["available"]:
        print node["nodeId"], "is offline"
```

Toggle a plug on endpoint 1 (cluster 6 is OnOff):

```python
system.matter.legacy.sendDeviceCommand("Matter", "5", 1, 6, "Toggle", {})
```

Read a temperature by numeric path (cluster 1026, attribute 0):

```python
values = system.matter.legacy.readAttribute("Matter", "7", "1/1026/0")
```

Pair a device from a Perspective button and show the result:

```python
try:
    nodeId = system.matter.legacy.commissionWithCode("Matter", self.getSibling("Code").props.text)
    self.getSibling("Status").props.text = "Added node " + nodeId
except Exception as e:
    self.getSibling("Status").props.text = "Failed: " + str(e)
```

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| `Server/Connected` is false | Read `Server/LastError`. Check that the server is running and that the gateway can reach the URL. In Docker, `localhost` is the gateway's own container, not the host. The provider retries every 10 seconds. |
| `LastError` says the schema version is incompatible | The server and the module don't share a schema version. Update whichever is older. |
| `LastError` says the module is not licensed | Activate a license or reset the trial. See [Licensing](#licensing). |
| Every device tag is `Bad_NotConnected` | The provider is disconnected or unlicensed. `Server/LastError` says which. |
| A node is missing | Check `Server/NodeCount` and `system.matter.legacy.getNodes()`. Write `true` to `Commands/Refresh` to reload every node from the server. |
| An attribute is missing from `Nodes/` | Its cluster may not be in the list above: set `ShowRawData` to `true` and look in `Raw Data/`. If the device gained endpoints, run its `Interview` command. |
| A write fails with Bad quality | The attribute is read-only on the device, or the tag is one of the read-only kinds. The gateway log has the device's status code. Send a cluster command instead. |
| Bindings broke after re-commissioning | The node's folder name followed its `NodeLabel`. Set the label back. |
| A command tag does nothing | Read `Commands/LastError`. The provider must be connected, and `Commission` needs `CommissionCode` written first. |
| The gateway won't load a self-built module | It's unsigned. Add `-Dignition.allowunsignedmodules=true` and restart the gateway fully. |

The provider logs under `com.matter.ignition.gateway.MatterTagProvider.<provider name>`. Set that
logger to DEBUG for more detail.

## FAQ

### Which Matter server should I use?

matterjs-server. It's the actively developed one. python-matter-server still works.

### Can the gateway talk to Matter devices without a Matter server?

No. The module is a client of a Matter server, and the server does the Matter networking.

### How do I give a device a stable name?

Write the name to the node's `NodeLabel`, either to the tag
`<node>/Raw Data/RootNode/BasicInformation/NodeLabel` (with `ShowRawData` on) or from a script:

```python
system.matter.legacy.writeAttribute("Matter", "5", "0/40/5", "Kitchen Plug")
```

The node's folder becomes `Kitchen Plug`. Many phone apps set this label too.

### Why are node IDs strings?

Matter node IDs are unsigned 64-bit numbers. Some, such as the IDs matterjs-server gives test nodes,
are too large for a Java `long` and would come out negative. Strings keep them exact.

### Can I use these tags in UDTs, history and alarms?

Yes; they're ordinary tags. Bind to tags under `Nodes/`, because `Raw Data/` disappears when
`ShowRawData` is turned off.

### Can I export or import the provider's tags?

You can export them, as a snapshot of the tree and its current values. You can't import, add, edit
or delete tags in a Matter provider: the tree always comes from the server.

## License

Copyright 2026 Kyvis Labs. Licensed under the [Elastic License 2.0](LICENSE): you may use, change
and redistribute it, commercially too, but not offer it as a hosted or managed service, work
around its license checks, or remove its notices. The gateway shows the license when you install
the module.
