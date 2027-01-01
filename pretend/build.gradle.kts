// Posts the kinds of notifications the emulator test needs, under the names of the apps they stand in
// for, because Phone Env treats those by name. Built on branches only, never part of a release.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.landen.pretend"
    compileSdk = 36
    defaultConfig {
        minSdk = 34
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
    flavorDimensions += "as"
    productFlavors {
        create("vpn") { dimension = "as"; applicationId = "com.tailscale.ipn"; resValue("string", "app_name", "Pretend VPN") }
        create("snaps") { dimension = "as"; applicationId = "com.snapchat.android"; resValue("string", "app_name", "Pretend Snaps") }
        create("chats") { dimension = "as"; applicationId = "com.groupme.android"; resValue("string", "app_name", "Pretend GroupMe") }
        create("shop") { dimension = "as"; applicationId = "com.maverik.pretend"; resValue("string", "app_name", "Maverik") }
        create("maps") { dimension = "as"; applicationId = "dev.landen.pretend.maps"; resValue("string", "app_name", "Pretend Maps") }
        create("tunes") { dimension = "as"; applicationId = "dev.landen.pretend.tunes"; resValue("string", "app_name", "Pretend Tunes") }
    }
    buildFeatures { resValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
