package com.yuroyami.pingy.buildplugins.appidentity

import org.jetbrains.amper.plugins.Configurable
import java.nio.file.Path

@Configurable
interface AppIdentitySettings {
    /** The values that every platform file must carry. */
    val identity: AppIdentity

    /** Package of the generated `BuildConfig` object. */
    val buildConfigPackage: String

    /** `module.yaml` of the Android app, relative to the module directory. */
    val androidModule: Path

    /** `AndroidManifest.xml` of the Android app, relative to the module directory. */
    val androidManifest: Path

    /** `project.pbxproj` of the iOS app, relative to the module directory. */
    val xcodeProject: Path
}

@Configurable
interface AppIdentity {
    /** The app name that users see: `android:label` and `PRODUCT_NAME`. */
    val appName: String

    /** The app version for Android and iOS, as `major.minor.patch`. */
    val version: String

    /** Counter for a new upload of the same version (0 to 9). It changes only the build number. */
    val rebuild: Int get() = 0

    /** `settings.android.applicationId` of the Android app. */
    val androidApplicationId: String

    /** `PRODUCT_BUNDLE_IDENTIFIER` of the iOS app target. */
    val iosBundleId: String
}
