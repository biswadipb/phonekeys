#!/bin/sh
# Build PhoneKeys for Mac.
#   ./build.sh        → PhoneKeys.app (menu bar app) and dist/PhoneKeys-mac.zip
#   ./build.sh cli    → phonekeys-server (Terminal version)
# Needs Xcode or the Command Line Tools (macOS offers to install them the first time).
set -e
cd "$(dirname "$0")"
MIN=12.0
FLAGS="-swift-version 5 -O"
CORE=Sources/Core/PhoneKeysCore.swift

if [ "$1" = "cli" ]; then
    swiftc $FLAGS $CORE Sources/CLI/main.swift -o phonekeys-server
    echo "Built ./phonekeys-server"
    exit 0
fi

BUILD=.build
APP=PhoneKeys.app
rm -rf "$BUILD" "$APP"
mkdir -p "$BUILD" "$APP/Contents/MacOS" "$APP/Contents/Resources" dist

# Universal binary: Apple silicon + Intel.
for arch in arm64 x86_64; do
    swiftc $FLAGS -parse-as-library -target $arch-apple-macos$MIN \
        $CORE Sources/App/PhoneKeysApp.swift -o "$BUILD/PhoneKeys-$arch"
done
lipo -create "$BUILD/PhoneKeys-arm64" "$BUILD/PhoneKeys-x86_64" -output "$APP/Contents/MacOS/PhoneKeys"

swift Tools/MakeIcon.swift "$BUILD/AppIcon.iconset"
iconutil -c icns "$BUILD/AppIcon.iconset" -o "$APP/Contents/Resources/AppIcon.icns"

VERSION=$(cat VERSION 2>/dev/null || echo 1.0)
cat > "$APP/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleName</key><string>PhoneKeys</string>
    <key>CFBundleDisplayName</key><string>PhoneKeys</string>
    <key>CFBundleIdentifier</key><string>com.phonekeys.mac</string>
    <key>CFBundleExecutable</key><string>PhoneKeys</string>
    <key>CFBundleIconFile</key><string>AppIcon</string>
    <key>CFBundlePackageType</key><string>APPL</string>
    <key>CFBundleShortVersionString</key><string>$VERSION</string>
    <key>CFBundleVersion</key><string>$VERSION</string>
    <key>LSMinimumSystemVersion</key><string>$MIN</string>
    <key>LSUIElement</key><true/>
    <key>LSApplicationCategoryType</key><string>public.app-category.utilities</string>
    <key>NSHighResolutionCapable</key><true/>
    <key>NSLocalNetworkUsageDescription</key>
    <string>PhoneKeys listens on your local network so the PhoneKeys app on your phone can type on this Mac.</string>
    <key>NSBonjourServices</key><array><string>_phonekeys._tcp</string></array>
</dict>
</plist>
PLIST

# Ad-hoc signature (no Apple developer account needed). macOS asks once before the first open.
xattr -cr "$APP"   # stray extended attributes would end up as "._" files and break the signature
codesign --force --sign - "$APP"

rm -f dist/PhoneKeys-mac.zip
ditto -c -k --norsrc --noextattr --keepParent "$APP" dist/PhoneKeys-mac.zip
echo "Built $APP and dist/PhoneKeys-mac.zip"
