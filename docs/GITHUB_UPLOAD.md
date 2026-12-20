# Upload VISTRA to GitHub and get the app on your phone

You do not need Android Studio. GitHub builds the APK for you.

## Part 1 - create the repository (2 minutes, on a computer)
1. Sign in at https://github.com (create a free account if needed).
2. Click **+** (top right) -> **New repository**.
3. Repository name: **Vistra**. Choose **Private** (only you can see it) or Public. Do NOT tick "Add a README". Click **Create repository**.

## Part 2 - upload the files
First unzip `Vistra.zip` on your computer. GitHub cannot read the zip itself. Open the extracted `Vistra` folder: you should see `app`, `gradle`, `docs`, `build.gradle.kts`, `gradlew` ...

### Option A - website upload (no tools)
1. On the new empty repository page click **uploading an existing file**.
2. Select everything INSIDE the `Vistra` folder (Ctrl+A) and drag it into the browser window. The project has fewer than 100 files, so one upload is enough.
3. Wait until all files are listed. Scroll down, click **Commit changes**.
4. The hidden folder `.github` (it builds the APK) is often skipped by drag-and-drop. Check that the repository shows a `.github` folder. If not:
   - Click **Add file -> Create new file**, type the name `.github/workflows/build.yml` (typing the slashes creates the folders),
   - paste the contents of `.github/workflows/build.yml` from the unzipped folder, click **Commit changes**.
   Likewise check that `.gitignore` exists; if missing, add it the same way (optional).

### Option B - Git command line (most reliable)
Install Git, open a terminal in the unzipped `Vistra` folder:
```
git init
git add .
git commit -m "VISTRA 1.1.0"
git branch -M main
git remote add origin https://github.com/<YOUR-USER-NAME>/Vistra.git
git push -u origin main
```
(Replace `<YOUR-USER-NAME>`. GitHub asks you to sign in; use a Personal Access Token as password if requested.)

## Part 3 - let GitHub build the app
1. Open the repository -> **Actions** tab. A run called **Build VISTRA APK** starts automatically (first time: click "I understand my workflows, enable them" if asked).
2. Wait 8-15 minutes for a green tick. A red cross means a build error: open the run, click the red step, copy the red error text and send it to Claude - it will be fixed.

## Part 4 - install on the Galaxy A25
Easiest way - a Release (the APK becomes a normal download):
1. In the repository click **Releases -> Create a new release**. Tag: `v1.1.0` (choose "Create new tag"), Title: VISTRA 1.1.0, click **Publish release**.
2. The Actions workflow runs again and attaches **Vistra.apk** to that release (refresh after ~10 min).
3. On the phone open the repository in the browser (sign in if Private), go to **Releases**, tap **Vistra.apk** to download.

Alternative - without a release: Actions -> latest green run -> **Artifacts -> Vistra-APK** (a zip, needs login) -> unzip with "My Files" -> `Vistra.apk`.

Install:
1. Tap the downloaded APK. Android asks to allow installs from this source (browser/My Files): allow it for this one time.
2. If **Play Protect** warns about an unknown app, choose **Install anyway** (the APK is signed with a debug key, not from the Play Store).
3. Open VISTRA, grant Camera, Microphone and Location when asked.
4. Optional: for hand gestures the app downloads an 8 MB model on first use (needs internet), unless the build already bundled it.

## Updating later
Change files, commit, push. Every push builds a new APK; create a new release tag (v1.1.1, v1.2.0 ...) for a downloadable APK. Install over the old one - settings are kept.
