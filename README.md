# Porch

**Your parcels, hand-drawn on your wrist.** A Pebble watchapp for anyone with a free
[17TRACK](https://api.17track.net/en) API key: see at a glance what's arriving today, then open a parcel for
where it is, when it's due and every scan along the way.

Every parcel is a little cardboard box with a face that shows how its trip is going:

| Status | The doodle |
|---|---|
| Waiting for the carrier | a puzzled box with a **?** |
| Label made | a box wearing its shipping label |
| On its way | a happy box with **wings** |
| Out for delivery | riding in the **van**, peeking out the back |
| Ready for pickup | a box under a map pin |
| Delivered | sitting on the **porch steps** with a heart |
| Problem / failed attempt | a sad box with a **plaster** (and a **!**) |
| Tracking expired | a sleepy box, **z** |

## Screens

- **The list.** The title says what's arriving today ("2 arriving today!"); colour watches mark those rows
  with an orange stripe. Each row shows your name for the parcel and when it's due.
- **A parcel.** Its status on a coloured block (green delivered, orange out for delivery, blue on its way,
  red problem), then where it is now, when it's expected and the tracking number.
- **Its history.** Keep scrolling: every carrier scan, newest first, grouped by day, on a wobbly timeline.
- **Nothing yet?** A cat naps on the empty porch until you add a parcel.

## Controls

| Button | Action |
|---|---|
| Up / Down | Move through the list, or scroll a parcel |
| Select | Open the parcel |
| **Long-press Select** | Ask 17TRACK again now |
| Back | Back to the list |

Answers are kept on your phone for 5 minutes, so opening Porch again is instant.

## Sync with Post

Use [Post](https://post.williamsfyi.com) (Mailflare)? In Porch's settings, tick **Sign in with Post when I save** and
save: Mailflare's own sign-in opens (with its 2-factor). Once signed in, Porch shows the packages Post finds in your
shipping emails, with their live status, and no 17TRACK key is needed. Parcels you add with a 17TRACK key show too.
Sign out from the same settings.

## Setup

1. **Get a 17TRACK API key** (free): sign up at [api.17track.net](https://api.17track.net/en), then
   **Settings → Security** for your key.
2. **Install Porch** on your watch.
3. **Open Porch's settings** in the Pebble phone app (the gear next to Porch).
4. Paste your key, add parcels (a name you'll recognise and the tracking number; 17TRACK works out the carrier),
   and tap **Save**. Up to 12 parcels.

Your key and parcels stay on your phone and are only sent to `api.17track.net`. Each new tracking number is
registered with 17TRACK once, which uses one unit of your 17TRACK quota (the free plan includes some each
month); checking on it after that doesn't.

## Building

Requires the [Pebble SDK](https://github.com/pebble-dev/pebble-tool).

```sh
pebble build
pebble install --emulator basalt
PORCH_DEMO=1 pebble build   # sample parcels, touring the screens (for screenshots)
```

GitHub Actions builds Porch for every watch on each push and puts emulator screenshots on the `screens`
branch.

Inspired by [Parcel Tracking](https://github.com/qichuan/pebble-parcel-tracking) by Zhang Qichuan (Ship24);
Porch is its own code and drawings, built for 17TRACK. GPL-3.0.

## Background updates

Porch can wake itself up to check your parcels, buzz when one moves (out for delivery, delivered, or a problem), and close again. In Porch's settings on your phone, choose how often: off, every 30 minutes, every hour (the default), every 3 hours, or twice a day. Less often saves your watch's battery. You can also have it skip the night (it checks only from 7 AM to 10 PM), skip wake-ups when the watch battery is below 20%, and turn the buzz off.

The watch plans one wake-up at a time with Pebble's wakeup service. A wake-up that finds nothing new closes Porch straight away. If something moved, Porch stays open for a minute so you can look.

## Porch for Android

`android/` is Porch as a phone app: your packages from Post's Package Tracking (found in your shipping emails,
followed live through 17TRACK), the same list as Post on the web, Post for Windows and Porch on your watch.

- **Shipments** with All / Shipping / To be shipped / Delivered tabs, each parcel's doodle box, store and carrier,
  and a coloured status line; past (archived) shipments; pull to refresh.
- **A parcel**: a map of where it's been scanned (OpenStreetMap), the status with a progress bar, and the timeline.
- **Add a shipment**: type, paste or scan the label's barcode; the carrier is worked out as you type.
- **Notifications** when a parcel is found, goes out for delivery, is delivered or has a problem.
- **Sign in** with Post (one tap when Post for Android is signed in), Mailflare's page in the browser (passkeys
  work), or your email and password. Porch keeps a device key you can remove in Post.

It replaces Packages inside Post for Android (from Post 1.0.57). Built in GitHub Actions; the unsigned builds go to
draft releases `build-v<version>` and are signed outside CI.

### New in 1.1

- **The carrier fills itself in as you type**, from the number's shape (UPS, USPS, FedEx, DHL, Amazon, OnTrac, LaserShip, and international post such as Royal Mail, Canada Post and China Post); other carriers it could be are one tap away.
- **Clipboard**: a tracking number you've copied is offered when you open Add.
- **Share to Porch** from any app (a shipping email, a tracking link), or select text and choose *Track with Porch*; Porch picks out the tracking numbers.
- **Home-screen widget** with upcoming deliveries.
- **Quiet hours** (10 PM to 8 AM by default, configurable): overnight updates wait until morning.
- **Day counter**, carrier colours, the last two scans on shipments that need attention, and a glow on shipments that just changed.
