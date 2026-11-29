# Fuel Smoothing for Torque

Fuel Smoothing is a plugin for **Torque Pro**. It reads the fuel-level sensor, holds the displayed level steady when fuel sloshes, and maps that smoothed level through one curve per tank. You get a steadier reading and a corrected (linearized) percent. The plugin does not write Torque's stock fuel level (012F). A custom PID can read the Corrected value so Torque's own fuel remaining and distance to empty use it.

It is not affiliated with Torque or Ian Hawkins.

The setup screen is one scrolling page. **Help** and **About** are on the title row.

## Smoothing

Braking, accelerating, cornering, and slopes move the fuel in the tank, so the raw level can swing by 10% or more. The plugin rejects those swings and changes the displayed level only slowly, at a limited rate.

**Smoothing τ seconds** adds exponential averaging on top of that. The range is 0 to 600. Zero means no extra averaging. The default is 0.

**Max skew %/s** is the most the smoothed level may change per second while driving. It must be greater than 0 and at most 10. The default is 0.05. If the smoothed level is slow to follow a real change, raise it a little (for example 0.1).

The smoothed reading is published as **[FuelSmooth] Smoothed Fuel Level** (short name SmFuel, id ffd001), in percent. Put it on any Torque dashboard.

Earlier versions published a corrected percent and a tank size for each of Chunk, Band, and Kalman, plus Remaining and DTE. Those names are no longer registered or written. The plugin does not blank them on connect, because a write under those names would create the entries again. In Torque, open **Manage extra PIDs** and delete leftover Chunk, Band, and Kalman rows, **Remaining** and **DTE** rows, any **0-equation** **[FixFuel]** or **[OldFord]** rows, and any second copy of a Smoothed, Corrected, or Tank Est reading. Keep the one entry per output that updates on the next connected drive (the live short names are SmFuel, Corr, and TankEst, plus each extra tank's smoothed and corrected names). Use Torque's own fuel remaining and distance to empty.

## Burn gate

While the engine is running, the plugin adds up the fuel used from Torque's fuel-flow reading. Fuel is counted only when RPM is above 0 and the flow reading is fresh and changing. A stale or held value is never counted. If the vehicle reports no RPM, a fresh, changing MAF reading is used instead. The first minute after connecting is a little more lenient while Torque's readings start.

Fuel is counted only while the engine runs. The plugin itself runs only while Torque is connected to the ECU, about once a second, and it stops when Torque disconnects.

Standard OBD fuel-rate readings and Torque's calculated fuel flow are always read as liters, which is how they are reported. You do not set that. Only a manufacturer-specific flow PID can need an override, `"flowUnit": "gal"` or `"l"`, in that profile's `profile.json`. There is no settings control for this yet. If fuel used looks about 3.8 times too high or too low, liters and gallons are mixed on that kind of PID.

Tank Est is written in Torque's own volume unit (gallons or liters). That unit is fixed when the plugin registers the reading with Torque, so a later unit change does not create a second Tank Est entry. The plugin does not publish fuel remaining or distance to empty, and it does not write 012F. Torque computes remaining and distance to empty from a custom PID that reads Corrected, the tank size in the Torque vehicle profile, and that profile's long-term mpg.

## Install and enable

You need Torque Pro (the paid Android app) and a working OBD-II adapter. Torque Lite does not support plugins. The fuel level has to be readable by one of the sources below.

1. Install Fuel Smoothing and Torque Pro.
2. In Torque, open **Settings → Plugins** and enable Fuel Smoothing.
3. Open Fuel Smoothing once and allow notifications.
4. In Android settings, set Fuel Smoothing's battery use to **Unrestricted**, so Torque can start the plugin in the background. If background start is denied, a "Tap to start Fuel Smoothing" notification appears. Tap it once.
5. Connect Torque to the vehicle.

If the **[FuelSmooth]** readings never appear in Torque, confirm the plugin is enabled, restart Torque, and open Fuel Smoothing once. If the plugin does not start in the background, set battery use to Unrestricted and tap the "Tap to start" notification when you see it.

## Help

![Help](images/phone/help.jpg)

**Help** opens a short quick start and **Full manual (online)**, which opens this manual.

## About

![About](images/phone/about.jpg)

**About** shows the version, the license, and the open-source libraries. **Privacy**, **Send feedback**, and **Tip** are on that page.

## Vehicle profile

![Upper setup screen](images/phone/setup-top.jpg)

Data is tied to the vehicle profile selected in Torque. A new Torque profile name gets its own plugin profile. Pick the right profile in Torque before you drive. The plugin cannot switch Torque's profile, and it cannot change Torque's tank capacity.

**Profile name** is the name of this profile. **Make** (with **Detect** beside the fuel source) is used only to decide which brand-specific fuel PIDs detection may try.

On connect, the plugin reads what the ECU provides (VIN, calibration ID, and similar). It uses that to notice when the selected Torque profile looks like a different vehicle:

- **Recording to …** means the plugin is sure this is a different, already-known vehicle. Data goes to that vehicle. Switch Torque's profile to match.
- A vehicle with a known VIN, or a new VIN, is used automatically. A different VIN under the same Torque profile is a different vehicle and gets its own profile, which learns its own sizes.
- A vehicle that sends no VIN is used automatically when exactly one saved no-VIN profile matches its protocol and supported-PID list, Torque already has that profile selected, and the live fuel level agrees (within 6 points) with the last trusted level recorded for it (frozen or stuck readings are skipped). Until the vehicle is decided, the plugin actively asks the vehicle for what it compares: it re-asks unanswered supported-PID lists, always runs the Ford 16C1 check on a no-VIN J1850 PWM vehicle, and requests fresh fuel readings instead of waiting for Torque's dashboard to poll them. This usually takes a few seconds after connecting; if no fresh level arrives within 90 seconds, it asks.
- Otherwise the plugin asks, for example **Confirm this is …** or **Which vehicle is this?**. When more than one saved profile could be this vehicle, the question lists every one of them plus **none, it's new**, which starts a new profile. **none, it's new** is offered in every question. The question is a heads-up notification that stays until answered, and the setup page shows it as a popup and a red banner. The notification has buttons only when there are three choices or fewer; with more, tap it to choose on the setup page. **Decide later** hides the popup while you look at other settings; the banner stays, and the popup returns the next time you open the page. Until you choose, the drive is held aside and is not learned from. If you do not choose before the drive ends, or a match times out, the drive is kept **unassigned** and is still not learned from. The setup page lists every unassigned drive so you can assign it to an existing vehicle or **none, it's new**. Unassigned drives are never deleted automatically. **Discard this drive** is the only way to throw one away, and only when you choose it.
- While a question is open, the dash still shows the live smoothed level, and each corrected percent reads the same as the smoothed level. No learned map is used until the vehicle is decided.

Each time Torque connects to the ECU, a new drive starts. The plugin does not assume anything about fuel used between drives. Readings during hard acceleration or braking, and shortly after stopping, are not trusted for learning. Fuel is still counted. Heavy work runs at the end of a drive (ECU disconnect). During a drive the last saved map is used.

When there is a fuel-flow reading but no valid level (no reply, a glitch, or an untrusted moment), the drive log stores the level as **-1**, never 0. Minus one means missing: every analysis skips it, and the fuel burned is still counted.

After several partial tanks, a learned map and its usable size settle. Fills and drives that cover a wide range of the gauge help the most.

## Fuel source

**Fuel source** is where the raw level comes from. It is stored per vehicle profile. A new profile starts at **None yet (Detect runs on connect)**. On the first connect the plugin tries the sources that fit the vehicle (brand-specific ones only when the make or VIN matches), one read-only request per second. A source is accepted only after several fresh, steady, non-zero readings. If two different sources agree, it is used and confirmed. Otherwise the plugin asks you, in a notification, to check it against the dash gauge and tap **Confirm**. Confirm is on the setup page and in the notification. Detection runs once per profile on its own. **Detect** on the setup page runs it again. You can also pick a source by hand.

The sources are:

- None yet (Detect runs on connect)
- SAE 012F Fuel Tank Level
- Mode 22 16C1 (Ford; uses Torque's "[FORD]Fuel Level" PID)
- Ford Mode 22 F42F
- GM Mode 22 12C5 %
- Chrysler 21A2 %
- Chrysler Fuel Level Average
- Toyota cluster 2129 (half-litre counts). The plugin logs the litres and uses a fixed level scale. Tank size is learned as for every other vehicle.
- Torque extra PID by long name

**Custom long name** is only for "Torque extra PID by long name": the exact long name of an extra PID you created in Torque.

**Additional tanks.** **Add additional tank** adds tanks, up to 8 in total. Tank 1 always stays. Each extra tank needs its own Torque extra PID (Mode 22, unique name — not 012F or Ford 16C1). Fuel use is charged only to the active tank. The active tank can be chosen directly or **From PID**, using a select PID whose value is the 1-based tank number. Do not wire a sender onto the PCM fuel-level pin; that causes false fills. Extra tanks publish `[FuelSmooth] Tank N Smoothed` and `Corrected`, with N the tank number. Tank 2 uses the shorter names Tank2 Smoothed and Tank2 Corrected.

A **"No fuel level this drive"** notification means the fuel source gave no usable level for a whole drive (at most one alert per drive). Check the adapter, or run **Detect**. The plugin never changes your source on its own. If the level stays blank or held, pick the correct source. For Mode 22 16C1, Torque must have the "[FORD]Fuel Level" PID. For a custom source, the long name must match exactly. The first few seconds after connecting are ignored while Torque's readings settle.

## Learned tank size

There is no tank size to enter in the plugin. One curve per tank drives the gauge. A linear curve matches the smoothed level one to one. **Auto-tune**, while on, lets a newly saved publishable Kalman fit replace that curve. Turning Auto-tune on does not apply a fit that already finished. **Load linear curve** and **Import** replace the curve and turn Auto-tune off. **Tank Est** is a display of size (from the curve, else a publishable Kalman fit, else a linear estimate from hard burn chains, else a tank size saved by an earlier version). It does not move the gauge.

Under **Curve**, the setup page shows the curve kind and version, the Auto-tune switch, Tank Est and its method, above-100% and reserve fuel when the curve has them, the low-smooth trigger when it is set, and the error chart stored for that tank. The chart's horizontal axis is gauge percent. It draws the active curve, the latest Kalman fit, and, for each hard burn chain, the gallons burned minus what a straight-line gauge of Tank Est size expects. Enter your tank size in the Torque vehicle profile, where Torque uses it for its own fuel remaining and distance to empty.

![Size lines and chart](images/phone/fits.jpg)

## Settings

![Lower setup screen](images/phone/settings.jpg)

| Setting | Valid values | Default | Meaning |
|---|---|---|---|
| Show fuel level in notification | on/off | on | Shows the level in the plugin's notification |
| Torque Fuel Level (012F) | | | The plugin does not write 012F. The card shows the Corrected long name and, when Torque has listed that PID, its Torque id and the equation `[that id]`. **Save 012F override** writes a one-row custom-PID file you import in Torque. If the id is not known yet, no equation is invented |
| Smoothing τ seconds | 0 – 600 (0 = no extra averaging) | 0 | Extra exponential averaging on top of slosh rejection |
| Max skew %/s | greater than 0, up to 10 | 0.05 | The most the smoothed level may change per second while driving |
| Verbose logging | on/off | off | Adds per-second lines to the Android log. Off by default |

**Odometer miles** is optional. Enter the reading and tap **Save pin** to anchor distance for this profile.

## Fills

Fills have no settings. The plugin does not need to catch a fill while it happens; drives are analyzed afterwards.

**On the dash.** The smoothed level normally changes at most at the max-skew rate, so a fill would take many minutes to show. To let the dash follow a real fill, the plugin waits until the vehicle has been stopped for 60 seconds (slosh and the parking slope settle; traffic-light stops are ignored), takes that settled parked level, and if the level then rises at least 15% above it and stays up for about 20 seconds, the smoothed level follows the pump directly until you drive away or the level clearly drops. If the engine is switched off at the pump and no readings arrive, the level read while stopped before the gap is used as the settled level. This changes only what is displayed. It does not reset anything, start a new chain, or refit a map. A smaller fill simply catches up at the skew rate.

**In the analysis.** At the end of each drive, the stored drives are checked for fuel added. Only levels read at speed (about 8 km/h or more, after 25 seconds of steady driving) are compared, never parked levels, because how the vehicle is parked (nose up or backed in) can move the gauge more than a small fill. When a drive starts at least 5% higher than the previous drive ended, or the level after a stop of a minute or more is at least 5% higher than before it, fuel was added. The maps do not train across that rise.

If the level ever gets stuck far above the real reading, the plugin re-syncs to the real reading after about 30 seconds stopped, or 2 minutes driving.

### Burn chains

Each stretch with no fuel added is a burn chain: the tank holds at least the fuel burned from the chain's highest level to its lowest. A chain does not need to start full or end empty. A fill, full or partial, ends the chain, and the next chain starts at the level reached after the fill.

When a drive starts at least 5% lower than the previous one ended, some driving was not recorded (for example with the phone not connected). That drop is the chain's gap. A long parked pause with little change is not a gap. A chain with no gap is a firm lower bound on tank size. A chain with a gap is kept too, as a softer bound, because the unrecorded driving may have hidden fuel added.

Chains are rebuilt from the stored drives at the end of every drive and saved per tank in `chains.json`. Each entry has the start level (`startPct`), end level (`endPct`), recorded fuel burned (`burnedGal`), total gap (`gapPct`, with the number of gaps), whether it is a firm bound (`hard`), its start and end times, the number of drives, and how it started and ended (`history`, `rise`, or `open` for the current chain). Chains do not move the gauge. When the curve has no usable gallons and there is no publishable Kalman size, hard chains can supply the Tank Est display (and that display's PID).

Keep driving and filling up. Early corrected values can be off. They improve as more partial tanks are logged.

## Data and privacy

Everything is stored on the phone, in the app's private storage: drive logs, learned maps, and profiles. All history is kept.

Logged fields are time, fuel level, fuel flow and its unit, speed, ECU status, and smoothing state. No location or GPS is recorded, and the app does not request location permission.

ECU identity (VIN, calibration ID, supported-PID lists) is stored per profile, only to recognize the vehicle. It is not written to the Android log. The log shows only the last 4 VIN characters and a hash of the calibration ID, even with verbose logging on.

No data is uploaded. The internet and billing permissions come from Google Play Billing (optional tips). The app connects to Google Play only after you tap **Tip**. **Send feedback** opens your email app with the app version, Android version, and device model filled in. You decide whether to send it.

Privacy policy: https://fuel-smoothing.lang.hm/privacy/

## Troubleshooting

- **No [FuelSmooth] PIDs in Torque.** Enable the plugin under Torque → Settings → Plugins. Restart Torque, then open Fuel Smoothing once.
- **Plugin does not start in the background.** Set battery use to Unrestricted. Tap the "Tap to start" notification if you see it.
- **"No fuel level this drive."** The source gave no usable level for that drive. Check the adapter, or run **Detect**.
- **Level stays blank or held.** Pick the correct fuel source. Match a custom long name exactly. Ignore the first few seconds after connecting. If a [FuelSmooth] gauge showed a value and then stayed blank, it is likely bound to a leftover twin entry; delete the extra [FuelSmooth] / 0-equation rows as above and add the gauge again while Torque is connected to the vehicle.
- **Fuel level stuck while the trip fuel used keeps rising.** The plugin asks Torque to refresh the fuel-level PID if the level has not moved while about 0.5 gal (or 1.5% of the learned tank) is burned, then treats that reading as stale so it is not used as the last recorded level for a later vehicle match.
- **Each [FuelSmooth] output appears twice in Torque.** Delete the copy that never updates (often a short name like Corr or Tank, or a 0-equation import). The plugin now registers, updates, and clears each output under the same long name, short name, and unit.
- **Fuel used looks about 3.8× too high or too low.** A manufacturer-specific flow PID has the wrong unit. Set that profile's `flowUnit`.
- **Data went to the wrong vehicle.** Select the right profile in Torque before the drive. Answer the vehicle question in the notification or on the setup page.
- **Corrected percent looks off.** More partial tanks tighten the estimate. Early values can be off.
- **Torque's fuel remaining or distance to empty looks off.** Torque computes those from the custom PID that reads Corrected, and from the tank size and long-term mpg in the Torque vehicle profile. The plugin does not write 012F. Compare that tank size with Tank Est on the setup page.
- **Smoothed level reacts slowly after a real change.** That is the max-skew limit. Raise it a little (for example 0.1).

## One curve

One curve per tank maps the smoothed level to the published corrected percent. A bundled linear curve leaves the percent unchanged. **Load linear curve** installs that curve and turns **Auto-tune** off. **Import** previews kind, usable gallons, the reliable maximum as a percent, fuel above 100%, reserve, and the low-smooth trigger, and warns when the file's vehicle or source differs. Confirming the preview loads that curve and turns Auto-tune off. A file that breaks the curve rules is refused.

While **Auto-tune** is on, a Kalman fit that was saved and is publishable replaces the curve. A fit the fitter refuses to save does not. Turning the switch on writes only the Auto-tune flag. If the current curve was imported, the switch asks you to confirm before it turns on. Cancel leaves it off.

**Export**, next to the vehicle profile, copies that vehicle's raw sessions, chains, curve, archived curves, Kalman model, shadow log, tank estimate, error chart, fills, gaps, Auto-tune flag, and the profile with the VIN removed, plus an English prompt and format note.

Add these to a Torque display:

| Name | Short | Unit | ID |
|---|---|---|---|
| [FuelSmooth] Smoothed Fuel Level | SmFuel | % | ffd001 |
| [FuelSmooth] Corrected | Corr | % | ffd01e |
| [FuelSmooth] Tank Est | TankEst | gal or L | ffd01f |

Corrected is the curve of the smoothed level. Tank Est is the display size described above. A PID that is not written is left alone.

When a stored Kalman file cannot be read, a notification is posted once. The title is **Map refitting**. The text is "Fuel Smoothing is refitting a map for %1$s. That fit reads 1:1 until its refit finishes." `%1$s` is the profile name. The gauge keeps using the curve already on disk.
