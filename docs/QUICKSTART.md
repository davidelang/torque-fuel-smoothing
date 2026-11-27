# Quick start

1. Install **Torque Pro (paid; Torque Lite does not support plugins)** and pair your OBD-II adapter.
2. Install **Fuel Smoothing for Torque**, open it once and allow notifications.
3. Set Fuel Smoothing's battery use to **Unrestricted** (Android settings → Apps).
4. In Torque, go to **Settings → Plugins** and check that Fuel Smoothing is enabled.
5. In Torque, select the **vehicle profile** for the car you're driving. Plugin data is kept per Torque profile, and the plugin checks the VIN/ECU identity against it.
6. Connect. On a new profile the **fuel source** is detected automatically; if asked, check the reading against your dash gauge and tap **Confirm** (or pick a source by hand on the setup page).
7. One curve drives the gauge. **Auto-tune** lets a new publishable Kalman fit replace it. **Load linear curve** replaces it and turns Auto-tune off. **Tank Est** shows a size and does not move the gauge.
8. In Torque, add gauges for **[FuelSmooth] Smoothed Fuel Level**, **[FuelSmooth] Corrected**, and **[FuelSmooth] Tank Est**. The plugin does not publish remaining fuel or distance to empty.
9. The plugin does not write 012F. On the setup page, **Save 012F override** writes a custom PID whose equation is the Corrected value. Import that file in Torque if you want existing gauges to follow it.
10. Drive normally and keep filling up. If you see a vehicle question, choose what to do with that drive. **Export** copies this vehicle's files.

The same quick start is on the app's main screen, with a link to the full manual.
