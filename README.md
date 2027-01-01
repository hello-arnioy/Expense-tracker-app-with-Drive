# Expense List

An Android expense checklist that saves to the user's own Google Drive.

**Install:** download [Expense-List.apk](Expense-List.apk) on an Android phone (Android 7 or newer) and open it.

## Features

- Add expenses with a price, tick them when paid, and see what is left to pay
- Expenses that repeat every month, with an optional last month or number of payments
- Unpaid expenses carry over to the current month
- Spending by category, month by month comparison and savings ideas
- Saves to an `Expense List` folder in the user's Google Drive, one file per month

## Project files

- `app/index.html`: the whole interface and the Drive sync logic
- `android/`: the Android shell (storage, Google sign-in, Drive requests) and icon
- `build.sh`: builds and signs `Expense-List.apk`

## Turn on Google Drive (once, about 10 minutes)

Google only lets registered apps into Drive. You do this once. People who use the app just tap Connect.

1. Open https://console.cloud.google.com and create a project.
2. Go to APIs & Services > Library, find **Google Drive API** and select Enable.
3. Open **Google Auth Platform**, choose Get started, and enter an app name and your email. For Audience choose **External**.
4. Under Data Access, add the scope `https://www.googleapis.com/auth/drive.file`.
5. Under Clients, select Create client, type **Android**, and enter:
   - Package name: `app.expenselist.mobile`
   - SHA-1: `5C:28:C2:2C:62:02:57:BC:EC:F5:DD:F7:E0:5A:C6:3D:E5:15:8B:25`
6. Under Audience, add your Gmail address as a test user.
7. In the app, open Drive and tap **Connect Google Drive**. It can take a few minutes for Google to accept a new registration.

While the project is in Testing, only listed test users can connect, and access ends every 7 days. Select **Publish app** under Audience to remove both limits. Google may ask for branding details first.

## What is stored in Drive

A folder called `Expense List` with one file per month, such as `2027-01.json`. The app can only see files it created.
Repeating expenses are added to each new month by the app when it is opened. Unpaid expenses stay in the month they belong to and also show on the current month's list.
If two phones change the same expense, the newest change is kept.

## Building

On Ubuntu, install `aapt apksigner zipalign dalvik-exchange android-sdk-platform-23` and a JDK, then run `VERSION=13 ./build.sh`, raising the number for each update.

The signing key is private and is not in this repository. To build updates that install over the released APK, put your own
`signing.keystore` and `signing.password` in `android/`. Without them the script makes a new key with a different SHA-1,
which has to be registered in Google Cloud.

## Design

- Dark, layered sheets with soft corners. A graphite card with a lime glow sums up the month on Expense and Spending. Lime is kept for progress, ticks and main actions.
- Eight categories, each with its own colour and Material Symbols Rounded icon. The category is picked from the expense name and can be changed.
- Plus Jakarta Sans and the icons are bundled, so the app works offline.
- Type scale: 16px multiplied by the golden ratio in half steps (1.272): 12.58, 16, 20.35, 25.89, 32.93, 41.89, 53.29. The values are the `--t-1` to `--t5` variables at the top of `app/index.html`.

## Third-party assets

- [Plus Jakarta Sans](https://github.com/tokotype/PlusJakartaSans), SIL Open Font License 1.1
- [Material Symbols](https://github.com/google/material-design-icons), Apache License 2.0
