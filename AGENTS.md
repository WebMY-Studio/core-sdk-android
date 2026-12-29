# WebMY Core SDK — Agent Guide

Reference for AI coding agents (Claude Code, Cursor, Copilot, etc.) implementing features in Android apps that depend on **WebMY Core SDK** (`com.github.WebMY-Studio.core-sdk-android:core` + optional monetization modules).

This file describes the *consumer-side* API surface — how to obtain SDK services, how to navigate, how to gate ads behind purchases, how to extend.

> **Always fetch the version matching the consumer's SDK version**, e.g.
> `https://raw.githubusercontent.com/WebMY-Studio/core-sdk-android/1.1.5/AGENTS.md`

**Since v1.0.0 the SDK has no DI framework.** Koin is gone entirely. Services are resolved via typed accessors on the `WebMY` object (`WebMY.analytics`, `WebMY.router`, `WebMY.billing`, …). There is no `by inject()`, no `koinInject()`, no `koinViewModel()`, no `extraModules`, no `KoinMode`. If the consumer app uses its own DI (Koin, Hilt, manual), bridge SDK services into it: `single { WebMY.billing }`.

---

## 1. Modules and dependencies

```kotlin
// settings.gradle.kts — repositories
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
        maven("https://artifactory.appodeal.com/appodeal") // only if using full :core-monetization-ads (ads)
        maven("https://verve.jfrog.io/artifactory/verve-gradle-release/") // only if using full :core-monetization-ads (ads)
    }
}

// consumer app/build.gradle.kts
dependencies {
    implementation("com.github.WebMY-Studio.core-sdk-android:core:<version>")

    // Optional — billing + Apphud only, no ad SDKs, no extra maven repos needed:
    implementation("com.github.WebMY-Studio.core-sdk-android:core-monetization-billing:<version>")

    // OR — Optional — billing + Apphud + Appodeal ads + mediation adapters:
    implementation("com.github.WebMY-Studio.core-sdk-android:core-monetization-ads:<version>")
}
```

- `:core` — service registry, Compose theme + base UI, Router (Navigation 3), Preferences, Analytics, RemoteConfig, Sharing, Biometrics, Network (OkHttp + Retrofit), single-activity host (`WebmyActivity`).
- `:core-monetization-billing` — Google Play Billing (`BillingManager`), Apphud, Facebook Android SDK, `PremiumUseCase`, paywall base ViewModels. No ad SDKs, no Appodeal/Verve maven repos. The Facebook SDK (`facebook-core`) declares the `com.google.android.gms.permission.AD_ID` permission; an app that must not declare it removes it in its manifest with `tools:node="remove"`.
- `:core-monetization-ads` — superset of `:core-monetization-billing` — adds Appodeal Ads (`AdsManager`), `DisplayAdUseCase`, and all mediation adapters.

There is **no separate `:core-ui` module** — Compose + base UI live inside `:core`.

### Package layout (v1.0.0)

Public API lives in shallow packages:

| Area | Package |
|---|---|
| Entry point, config, errors | `us.webmy.core` (`WebMY`, `WebMYConfig`, `NetworkConfig`, `AmplitudeServerZone`, `SdkError`, `logAndRecordToCrashlytics`, `installUi`) |
| Analytics | `us.webmy.core.analytics` |
| Preferences | `us.webmy.core.prefs` |
| Biometrics | `us.webmy.core.biometrics` |
| Remote config | `us.webmy.core.remoteconfig` |
| Sharing | `us.webmy.core.sharing` |
| Network | `us.webmy.core.network` |
| Theming | `us.webmy.core.theme` |
| Compose components | `us.webmy.core.components` |
| Navigation | `us.webmy.core.navigation` |
| Base VM / Activity / Onboarding | `us.webmy.core.presentation` |
| Utils (`Legal`, `ActivityProvider`, `Result.flatMap`, `suspendRunCatching`, flow helpers) | `us.webmy.core.util` |
| Billing | `us.webmy.core.monetization.billing` + `.paywall` |
| Ads | `us.webmy.core.monetization.ads` |

Anything under `us.webmy.core.internal.*` (or `...billing.internal` / `...ads.internal`) is **not API**: classes are Kotlin-`internal` or annotated `@InternalWebmyApi` (`@RequiresOptIn`, level ERROR). Never suggest opting in from consumer code.

### Required manifest placeholders

Both monetization modules ship manifest `meta-data` with placeholders, so the consumer app must declare them or manifest merging fails:

```kotlin
// consumer app/build.gradle.kts
android {
    defaultConfig {
        manifestPlaceholders += mapOf(
            // :core-monetization-billing (Facebook SDK) — also required transitively by :core-monetization-ads
            "FACEBOOK_APP_ID" to "<your-facebook-app-id>",
            "FACEBOOK_CLIENT_TOKEN" to "<your-facebook-client-token>",

            // :core-monetization-ads only
            "ADMOB_APPLICATION_ID" to "<your-admob-app-id>",
        )
    }
}
```

---

## 2. Initialization

In consumer's `Application` subclass:

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()

        WebMY.init(
            WebMYConfig(
                application = this,
                isDebug = BuildConfig.DEBUG,              // required; debug builds send no analytics
                amplitudeKey = BuildConfig.AMPLITUDE_KEY, // optional
                amplitudeServerZone = AmplitudeServerZone.EU, // optional, default EU
                remoteConfigUpdateInterval = 1.hours,     // optional
                remoteConfigDefaults = mapOf("welcome_message" to "Hello"), // optional
                network = NetworkConfig(
                    enableHttpLogging = BuildConfig.DEBUG,
                    interceptors = listOf(MyAuthInterceptor()),
                ),
                onError = { error -> logAndRecordToCrashlytics(error) }, // optional, this is the default
            )
        )
        WebMY.installUi(
            extraPalettes = listOf(                        // optional custom themes
                ThemePalette(id = "accent", isDark = true, palette = AccentColorsPalette()),
            ),
        )

        // Optional extensions:
        WebMY.initBilling(
            subscriptionProductIds = setOf("yearly_premium", "monthly_premium"),
            oneTimeProductIds = setOf("coins_100"),
            consumableProductIds = setOf("coins_100"),     // subset of oneTimeProductIds
            premiumProductIds = setOf("yearly_premium", "monthly_premium"),
            onConsumablePurchased = { purchase -> wallet.deliver(purchase) }, // required with consumables, see §6
        )
        WebMY.initApphud(BuildConfig.APPHUD_KEY)
        WebMY.initAds(
            appodealKey = BuildConfig.APPODEAL_KEY,
            testMode = BuildConfig.DEBUG,                  // optional, default: app is debuggable
            throttleConfigProvider = {
                InterstitialThrottleConfig(firstSkipAdsAmount = 3, skipAdsAmount = 2)
            },
        )
        // Starts Appodeal if no consent form is needed (§7); without init no ad is shown
        appScope.launch { WebMY.ads.init(canShowConsentForm = false) }
    }
}
```

Rules:
- Every init function (`init`, `installUi`, `initBilling`, `initApphud`, `initAds`) runs once per process and is thread-safe. A repeated call logs a warning and does nothing.
- Order: `init` first. `installUi`, `initBilling`, `initApphud` work in any order after it. `initAds` needs `initBilling`.
- `initBilling` connects to Google Play right away: restores purchases, acknowledges unacknowledged ones, delivers undelivered consumables.
- `installUi()` registers Router, theming, sheets, onboarding prefs. LIGHT and DARK palettes are always registered; `extraPalettes` appends custom ones.
- `initAds` requires `initBilling` first (it needs `PremiumUseCase`). Calling it earlier throws `IllegalStateException` with an actionable message; after `initBilling` it can be called again.
- `initAds` only registers the ads services. Appodeal starts on `suspend WebMY.ads.init(canShowConsentForm)`, which the app calls after `initAds` (see §7). `appScope` above is the app's own `CoroutineScope`.
- Accessing an accessor before its init step throws `IllegalStateException` with a message naming the missing call.

---

## 3. Single-activity host

Pure Compose, Navigation 3 — no fragments, no XML. Consumer's `MainActivity` extends `WebmyActivity` and declares its screens:

```kotlin
data object HomeKey : NavKey
data class DetailsKey(val id: String) : NavKey

class MainActivity : WebmyActivity() {
    override fun startScreen(): NavKey = HomeKey

    override fun EntryProviderScope<NavKey>.screens() {
        entry<HomeKey> { HomeScreen() }
        entry<DetailsKey> { key -> DetailsScreen(key.id) }
    }
}
```

Manifest:
```xml
<activity android:name=".MainActivity" android:exported="true">
    <intent-filter>
        <action android:name="android.intent.action.MAIN"/>
        <category android:name="android.intent.category.LAUNCHER"/>
    </intent-filter>
</activity>
```

`WebmyActivity` automatically:
- Wraps content in `AppTheme`.
- Renders the back stack owned by `Router` through a Navigation 3 `NavDisplay`.
- Hosts a Compose overlay for bottom sheets (`Navigation.Sheet`).
- Extends `FragmentActivity` purely because `androidx.biometric` requires one — no fragment is ever added.

The back stack survives configuration changes (it lives in the `Router` singleton). A fresh launch of `WebmyActivity` (`savedInstanceState == null`) resets it to `startScreen()`, and so does process death.

**There are no `BaseFragment` / `BaseComposeFragment`** — screens are plain composables keyed by `NavKey`. Screen arguments travel inside the key (`DetailsKey(id = "42")`), not in Bundles.

---

## 4. ViewModels and navigation

```kotlin
class HomeViewModel : BaseViewModel() {
    fun onSettingsClick() = navigateTo(screen(SettingsKey(userId = "42")))
    fun onBackClick() = navigateTo(Navigation.Back)
    fun onLinkClick(url: String) = navigateTo(Navigation.Browser(url))
}
```

`BaseViewModel` (`us.webmy.core.presentation`) provides:
- `navigateTo(nav): Result<Unit>` — synchronously calls `WebMY.router.go(nav)`. Order preserved, no flows, no drops.
- `navigateWhenResumed(nav)` — waits until a `WebmyActivity` is RESUMED, then navigates; a failure goes to `WebMYConfig.onError`.

In composables, navigate via `WebMY.router.go(...)`.

Available `Navigation` cases (sealed, `us.webmy.core.navigation`):
- `Screen(key, addToBackStack)` — use helper `screen(key, addToBackStack = true)`
- `Root(key)` — reset stack to a single root
- `Back`, `PopUpTo(key, inclusive = false)`
- `Browser(url)`, `Email(email, subject, text)`, `GooglePlay(applicationId)`, `RateApp`
- `Finish`
- `Sheet(content: @Composable () -> Unit)`, `DismissSheet`

There is **no `Navigation.Auth`, `Navigation.Ad` or `Navigation.Purchase`** — use `WebMY.biometrics`, `WebMY.displayAd` and `WebMY.billing` directly.

`go()` failures are `SdkError`s: `NoForegroundActivity` (intents need a resumed Activity), `SdkError.Navigation.NoAppFound` (no app handles the intent), `SdkError.Navigation.KeyNotInBackStack` (`PopUpTo` with an unknown key). `RateApp` succeeds once the request is sent; a failed review flow goes to `onError`.

ViewModel construction is plain — no DI required. A screen payload is just a constructor parameter taken from the `NavKey`:

```kotlin
class DetailsViewModel(private val id: String) : BaseViewModel()

// in the entry:
entry<DetailsKey> { key ->
    val vm: DetailsViewModel = viewModel { DetailsViewModel(key.id) }
    DetailsScreen(vm)
}
```

---

## 5. SDK services — typed accessors

All services are singletons behind `WebMY`, created on first access. Exceptions: `ActivityProvider` is created in `init` (it must see the first Activity), `BillingManager` in `initBilling` (it connects to Play at app start). No injection framework involved.

### From `:core` (available after `WebMY.init`)
| Accessor | Type | Purpose |
|------|------|---------|
| `WebMY.analytics` | `AnalyticsManager` | `logEvent(name, props)` (Amplitude) + `logFirebase(name, bundle)` |
| `WebMY.preferences` | `Preferences` | SharedPreferences wrapper + Flows (`stringFlow/booleanFlow/intFlow/longFlow/stringSetFlow`) |
| `WebMY.sharing` | `SharingManager` | `shareContent / shareText / shareEvent` |
| `WebMY.biometrics` | `BiometricsService` | `suspend performSessionAuthentication / performOneTimeAuthentication` |
| `WebMY.network` | `NetworkApiCreator` | `create<MyApi>(baseUrl)` Retrofit factory |
| `WebMY.httpClient` | `OkHttpClient` | the SDK's singleton OkHttp client |
| `WebMY.activityProvider` | `ActivityProvider` | resumed Activity: `resumed: StateFlow<Activity?>`, `current` nullable, `requireCurrent()` throws `SdkError.NoForegroundActivity` |
| `WebMY.remoteConfig` | `RemoteConfigManager` | `suspend getString/getBoolean/getLong/getDouble` — throws unless `remoteConfigUpdateInterval` was set |

### After `WebMY.installUi()`
| Accessor | Type | Purpose |
|------|------|---------|
| `WebMY.router` | `Router` | navigation events + `backStack` |
| `WebMY.theme` | `WebmyThemeController` | theme switching/observing |
| `WebMY.onboardingPreferences` | `OnboardingShownPreferences` | onboarding-shown flag, `flow() / value() / setValue()` |

### From `:core-monetization-billing` (after `WebMY.initBilling`; also present in `:core-monetization-ads`)
| Accessor | Type | Purpose |
|------|------|---------|
| `WebMY.billing` | `BillingManager` | `state: StateFlow<BillingState>`, `retry()`, `subscribeProducts(): Flow<List<Product>>`, `suspend purchase(productId, offerToken = null): PurchaseOutcome`, `awaitInitialized()`, `canBePurchased(id)` |
| `WebMY.premium` | `PremiumUseCase` | `premiumState: StateFlow<PremiumState>` (`Unknown`/`Premium`/`Free`), extensions `suspend isPremium()`, `isPremiumFlow` |

### From `:core-monetization-ads` only (after `WebMY.initAds`)
| Accessor | Type | Purpose |
|------|------|---------|
| `WebMY.displayAd` | `DisplayAdUseCase` | `showBanner(container) / hideBanner(container)`, `showInterstitial(source)`, `suspend showReward(placement, source): RewardResult`, `rewardReady(placement): StateFlow<Boolean>` — premium gating + throttle built in |
| `WebMY.ads` | `AdsManager` | low-level Appodeal wrapper: `suspend init(canShowConsentForm): Boolean` starts Appodeal (see §7); for showing ads prefer `WebMY.displayAd` |

---

## 6. Billing — purchase flow

```kotlin
class PaywallViewModel : BaseViewModel() {
    private val billing = WebMY.billing

    val products = billing.subscribeProducts()
        .map { it.filterIsInstance<Product.Subscription>() }

    fun onBuyClick(productId: String) {
        viewModelScope.launch {
            when (val outcome = billing.purchase(productId)) {
                PurchaseOutcome.Success   -> navigateTo(Navigation.Back)
                PurchaseOutcome.Pending   -> showSnackbar("Payment pending")
                PurchaseOutcome.Cancelled -> Unit
                is PurchaseOutcome.Failed -> showError(outcome.error.message)
            }
        }
    }
}
```

Or extend a base paywall VM (`us.webmy.core.monetization.billing.paywall`):
```kotlin
class MyPaywallViewModel : BasePlanListPaywallViewModel(
    paywallPlace = "onboarding",
    config = PlanListPaywallConfig(...),
    billingManager = WebMY.billing,
    analyticsManager = WebMY.analytics,
)
```

Subclasses available:
- `BaseOfferPaywallViewModel(paywallPlace, config: OfferPaywallConfig, billingManager, analyticsManager)` — single offer screen (regular price + discount). UI state: `OfferUiState`.
- `BasePlanListPaywallViewModel(paywallPlace, config: PlanListPaywallConfig, billingManager, analyticsManager)` — selectable plan list. UI state: `PaywallUiState` (wraps `SubscriptionsUiModel` per plan).

Both extend `BasePaywallViewModel(paywallPlace, billingManager, analyticsManager)`, which pre-wires `purchase()` + `paywall_shown` / `paywall_closed` / `purchase_*` analytics events (with `paywall_place`) and exposes:
- `purchaseState: StateFlow<PurchaseUiState>` — `Idle`, `InProgress`, `Pending`, `Failed(error)`; after showing the error call `onPurchaseErrorShown()`. `purchaseState.messageRes` (since 1.1.1) is a translated string for `Failed` ("try again") and `Pending` ("waiting for confirmation"), null otherwise; show it under the purchase button. A `Failed` text goes away on the next tap, which sets `InProgress`.
- `billingState: StateFlow<BillingState>` — on `Failed` show an error with a button calling `onRetryClick()`.
- `protected open fun onPurchaseSuccess(productId)` — default `Navigation.Back`.
- `onCloseClick()` — goes back and logs `paywall_closed` (since 1.1.3). Call it from the close button and from system back: `BackHandler(onBack = viewModel::onCloseClick)`. Don't log your own `paywall_closed`. Closing after a purchase is not logged.

### Products
`BillingManager.subscribeProducts()` returns `Flow<List<Product>>` with:
- `Product.OneTime(id, isPurchased, title, formattedPrice, consumable)`
- `Product.Subscription(id, isPurchased, title, offers: List<Offer>)` — `Offer(basePlanId, offerId, offerToken, phases)`, `Phase(formattedPrice, billingPeriod, priceMicros, ...)`; `defaultOffer` = the first offer Play returned, `phases` = its phases. Pass an `offerToken` to `purchase()` to buy a specific offer.

Products Play did not return (or subscriptions without offers) are missing from the list and reported to `onError` as `SdkError.Billing.ProductsNotFound`.

For non-consumables the SDK acknowledges. `isPurchased` turns `true` as soon as Play reports the purchase as PURCHASED, before the acknowledgement. A purchase left unacknowledged (app killed right after payment, pending payment completed while the app was closed) is acknowledged on the next start; Play refunds purchases that stay unacknowledged for 3 days.

### Consumables
`isPurchased` is always `false` for consumables. Deliver them only in `onConsumablePurchased` passed to `initBilling`, never on `PurchaseOutcome.Success`:
```kotlin
WebMY.initBilling(
    oneTimeProductIds = setOf("coins_100"),
    consumableProductIds = setOf("coins_100"),
    onConsumablePurchased = { purchase ->
        if (!wallet.isDelivered(purchase.purchaseToken)) {
            wallet.add(coins = 100 * purchase.quantity, purchaseToken = purchase.purchaseToken)
        }
        true // delivered: the SDK consumes the purchase now
    },
)
```
It is called on a background thread right after a purchase, after a pending payment completes, and on app start for purchases not delivered earlier (app killed after payment, paywall closed during payment). Return `false` or throw to keep the purchase until the next start. The same purchase can arrive twice (delivered, but consuming failed), so store delivered `purchaseToken`s.

### Premium check
```kotlin
if (WebMY.premium.isPremium()) hideAds() else showInterstitial()
```
Premium = a purchased product from `premiumProductIds` passed to `initBilling`; if that set is empty, any purchased non-consumable product. `premiumState` is `Unknown` only on the first launch until Play answers; after that the last known value is stored and kept across restarts and billing errors. `isPremium()` waits up to 2 s while the state is `Unknown`, then returns `false`.

---

## 7. Ads — `DisplayAdUseCase`

```kotlin
class GameViewModel : BaseViewModel() {
    private val ads = WebMY.displayAd

    /** Show or enable the "watch ad" button only while an ad is loaded (false offline). */
    val watchAdAvailable: StateFlow<Boolean> = ads.rewardReady(placement = "double_coins")

    fun onLevelComplete() {
        ads.showInterstitial(source = "level_complete") // skipped if premium, throttled by config
    }

    fun onWatchAdClick() {
        viewModelScope.launch {
            when (ads.showReward(placement = "double_coins")) {
                RewardResult.Rewarded -> grantCoins(20)
                RewardResult.NotFinished -> Unit
                RewardResult.Unavailable -> showMessage("Ad is not available, try later")
                RewardResult.Premium -> grantCoins(20) // or hide the button for premium users
            }
        }
    }
}
```

The SDK never grants a reward: `showReward` reports what happened and the app decides.
- `Rewarded` — watched to the end.
- `NotFinished` — closed before the end.
- `Unavailable` — no ad was shown: none loaded (offline, no fill), another rewarded ad is on screen, no resumed Activity, or Appodeal failed to show it. Do not grant.
- `Premium` — premium user, no ad shown.

`showReward` suspends until the ad is closed; cancelling the coroutine drops the result but leaves the ad on screen. `rewardReady` updates when Appodeal loads, shows, closes or expires a rewarded ad; collect it, its `value` without collectors may be stale.

Premium gating + interstitial throttling are inside the `DisplayAdUseCase` implementation. `throttleConfigProvider` is called on the first interstitial of a non-premium user, and its first successful result is kept for the process lifetime. If it throws, that call uses `InterstitialThrottleConfig.Default`, the error goes to `onError`, and the next interstitial calls the provider again. `InterstitialThrottleConfig` requires `firstSkipAdsAmount >= 0` and `skipAdsAmount >= 1`. Apart from `init`, do not call `WebMY.ads` (raw `AdsManager`) directly unless bypassing premium intentionally.

### Starting Appodeal and the consent form

`suspend fun AdsManager.init(canShowConsentForm: Boolean): Boolean` (since 1.1.5). Appodeal opens the consent form by itself while starting if the user has to answer it (EEA, UK, Switzerland) and has not yet. Call `init` twice:

| Call | When | What it does |
|------|------|--------------|
| `init(canShowConsentForm = false)` | every app start | Checks the consent status without showing the form. Not required or already answered: starts Appodeal, returns `true`. Required or unknown (offline): starts nothing, returns `false` |
| `init(canShowConsentForm = true)` | tap on "watch ad" | Already started: returns `true` right away. Otherwise starts Appodeal, shows the form if needed, returns after it is closed. A refusal in the form is also `true`. `false`: Appodeal failed to start and will not retry until the app restarts |

```kotlin
fun onWatchAdClick() {
    viewModelScope.launch {
        if (!isOnline()) return@launch showMessage("No internet")
        if (!WebMY.ads.init(canShowConsentForm = true)) return@launch showMessage("Ad is not available, try later")
        withTimeoutOrNull(10.seconds) { ads.rewardReady(placement = "double_coins").first { it } }
        when (ads.showReward(placement = "double_coins")) { /* as above */ }
    }
}
```

- Appodeal starts once per process; parallel and later calls get the same result. Cancelling a call does not stop the start.
- Offline, `init(canShowConsentForm = true)` waits for the network without a limit, and the form can appear when the network returns. Check the network before the call.
- Do not count the time inside `init` toward the video timeout: the user may be reading the form.
- Do not store your own "consent was given" flag: Appodeal and Google keep the answer and ask again when it expires.

---

## 8. Biometrics

```kotlin
viewModelScope.launch {
    WebMY.biometrics.performSessionAuthentication() // Result<Unit>; no-op if already authed this session
        .onSuccess { unlockScreen() }
        .onFailure { showError(it.message) }
}
```

Safe to call from a ViewModel `init`: waits up to 5 s for a resumed Activity. If the device has no screen lock, opens the system settings and continues when the user comes back. Never throws. Failures: `SdkError.Biometrics.Unavailable`, `SdkError.Biometrics.Failed` (check `isCancelledByUser`), `SdkError.NoForegroundActivity`, `SdkError.NotSupported` (the Activity is not a `FragmentActivity`; `WebmyActivity` is).

---

## 9. Preferences

```kotlin
val prefs = WebMY.preferences

prefs.putString("user_name", "John")
val name = prefs.getString("user_name") // nullable, no default
val email = prefs.getString("email", "default@x.com")

// Reactive
prefs.stringFlow("user_name").collect { ... }
prefs.booleanFlow("dark_mode", defaultValue = false).collect { ... }

// Batch
prefs.edit {
    putString("a", "1")
    putInt("b", 2)
}
```

For one-off boolean flags, create your own `SingleValuePrefs<T>` impl (mirror `OnboardingShownPreferences`, both in `us.webmy.core.prefs`).

---

## 10. Remote Config

Only registered if `WebMYConfig(remoteConfigUpdateInterval = ...)` is non-null AND `google-services.json` is set up. `WebMY.remoteConfig` throws otherwise.

```kotlin
viewModelScope.launch {
    WebMY.remoteConfig.getString("welcome_message")
        .onSuccess { showWelcome(it) }
}
```

`getString/getBoolean/getLong/getDouble` are suspend; they wait for the first fetch attempt. If it fails, values come from the last successful fetch or from `WebMYConfig(remoteConfigDefaults = ...)`, the failure goes to `onError`, and the fetch is retried in the background. Failures: `SdkError.RemoteConfig.MissingKey` (no fetched and no default value), `SdkError.RemoteConfig.WrongType`.

---

## 11. Analytics

```kotlin
WebMY.analytics.logEvent("button_click", mapOf("screen" to "home"))  // Amplitude
WebMY.analytics.logFirebase("level_up", bundleOf("level" to 5))       // Firebase
```

Amplitude is enabled only if `WebMYConfig(amplitudeKey = ...)` is non-null and `isDebug` is false. Events go to the EU data center unless `WebMYConfig(amplitudeServerZone = AmplitudeServerZone.US)`. Firebase Analytics is always available (requires `google-services.json` + Firebase plugin in consumer app).

`WebMYConfig(isDebug = true)` (since 1.1.2; pass `BuildConfig.DEBUG`) turns analytics off: Amplitude is not created even with a key, and Firebase Analytics collection is disabled. Crashlytics and Remote Config are not affected. Verify events on a release build. A debug-only `null` Amplitude key or `firebase_analytics_collection_enabled = false` manifest entry is no longer needed.

---

## 12. Sharing

```kotlin
WebMY.sharing.shareText("Check this out: https://example.com")
WebMY.sharing.shareContent(ContentSharing(
    text = "screenshot",
    file = FileSharing(uri = fileUri, mimeType = "image/png"),
))
WebMY.sharing.shareEvent(EventSharing(title = "Meeting", startTime = ..., endTime = ...))
```

Requires a resumed Activity — usually fine when triggered by user interaction. These functions throw instead of returning `Result`: `SdkError.NoForegroundActivity` without a resumed Activity, `ActivityNotFoundException` when no app handles the intent (e.g. no calendar app for `shareEvent`).

---

## 13. Network

```kotlin
val api: MyApi = WebMY.network.create("https://api.example.com/")
```

OkHttp client is a singleton (`WebMY.httpClient`) built from `NetworkConfig`. To add interceptors at init time, pass them in `WebMYConfig.network.interceptors`. To enable HTTP body logging, pass `enableHttpLogging = true`.

---

## 14. Theming

`AppTheme { content() }` (in `us.webmy.core.theme`) wraps Material3 with the active WebMY palette + typography + spacings. `WebmyActivity` already wraps its content, so inside any SDK-hosted screen just read tokens:
```kotlin
WebmyTheme.colors.textAndIconsPrimary
WebmyTheme.typography.bodyM
WebmyTheme.spacings.spacing16
```

Pre-built composables in `us.webmy.core.components`: `WebmyButton`, `WebmyText`, `WebmySurface`, `WebmySwitch`, `WebmyCircularProgressIndicator`, plus `VerticalSpacer { spacing16 }` / `HorizontalSpacer { spacing8 }` (lambda receives `WebmySpacings`).

### Multi-theme model

The SDK supports an arbitrary number of themes (not just light/dark). A theme is a single object:
```kotlin
class ThemePalette(
    val id: ThemeId,        // typealias ThemeId = String
    val isDark: Boolean,    // drives status-bar / nav-bar icon contrast
    val palette: ColorsPalette,
)
```
Built-in ids live in `BuildInThemeIds.LIGHT` / `BuildInThemeIds.DARK` (`DEFAULT = LIGHT`). The SDK does **not** store a display name — the consumer app owns the `id → title` mapping, so adding/renaming a theme never touches the SDK.

Built-in themes: **Light** (default) and **Dark**. The chosen theme is **persisted automatically** and survives process restart. Status-bar / navigation-bar icon appearance follows the active theme's `isDark` automatically.

### Switching / observing the theme

`WebMY.theme` (a `WebmyThemeController`) is the single entry point:
```kotlin
val controller = WebMY.theme

controller.themes                // List<ThemePalette> — all registered themes (for a picker)
controller.theme                 // StateFlow<ThemeId> — currently selected id
controller.select(themeId)       // change + persist; every AppTheme recomposes
controller.palette(themeId)      // ColorsPalette for an id (falls back to default)
controller.isDark(themeId)       // Boolean for an id
controller.get(themeId)          // the ThemePalette for an id (falls back to default)
```

Theme picker example — title is resolved consumer-side by id:
```kotlin
@StringRes
fun themeTitleRes(id: ThemeId): Int = when (id) {
    BuildInThemeIds.DARK -> CoreR.string.webmy_theme_dark   // us.webmy.core.R
    "accent"             -> R.string.theme_accent           // your app's R
    else                 -> CoreR.string.webmy_theme_light
}

@Composable
fun ThemePicker() {
    val controller = WebMY.theme
    val current by controller.theme.collectAsState()
    controller.themes.forEach { theme ->
        Row(Modifier.clickable { controller.select(theme.id) }) {
            Text(stringResource(themeTitleRes(theme.id)))
            if (current == theme.id) Text("✓")
        }
    }
}
```
> Built-in `webmy_theme_light` / `webmy_theme_dark` strings live in `:core`. With non-transitive R classes (AGP default), reference them via the core package R: `us.webmy.core.R` (aliased `CoreR` above), not your app's `R`.

### Implementing a new theme (consumer side)

1. **Define a palette** — subclass `ColorsPalette` (in `us.webmy.core.theme`), override every token (Compose `Color`). `ColorsPalette` is color-only; `isDark` lives on the `ThemePalette`:
```kotlin
class AccentColorsPalette : ColorsPalette() {
    override val backgroundPrimary = Color(0xFF1A1230)
    override val textAndIconsPrimary = Color(0xFFEDE9FB)
    // ... override ALL remaining tokens
}
```

2. **Register it via `installUi`** — no DI, no qualifiers:
```kotlin
WebMY.installUi(
    extraPalettes = listOf(
        ThemePalette(id = "accent", isDark = true, palette = AccentColorsPalette()),
    ),
)
```
Set `isDark` correctly — it drives status-bar icon contrast when this theme is active. Do not register two palettes with the same id: `get` / `palette` / `isDark` use the last one, but `themes` lists both, so a picker shows the id twice.

3. **Map the id to a display name** wherever you render the picker (your `strings.xml` + a `when(id)` like `themeTitleRes` above). The SDK never asks for it.

4. **Select it** anywhere: `WebMY.theme.select("accent")`.

Notes:
- Adding a new color token to `ColorsPalette` in a future SDK version is a breaking change for consumer palettes (it's an `abstract` member) — pin your SDK version and re-build palettes on upgrade.
- One-off palette override for a subtree: `AppTheme(colors = MyPalette(), isDark = true) { ... }` — the `AppTheme` overload with explicit colors needs no registered theme.

---

## 15. Errors

Failures the SDK reports are `SdkError`s (`us.webmy.core.SdkError`), grouped by area:
- `SdkError.NoForegroundActivity`, `SdkError.NotSupported(reason)`
- `SdkError.Unexpected(cause)` — an exception caught inside an SDK coroutine instead of crashing the app
- `SdkError.Navigation.{ KeyNotInBackStack, NoAppFound, ReviewFlowFailed }`
- `SdkError.Billing.{ FlowFailed, ProductsNotFound, AcknowledgeFailed, ConsumeFailed, ConsumableDeliveryFailed }`
- `SdkError.Ads.{ InitializationFailed, ShowFailed, ThrottleConfigFailed }`
- `SdkError.RemoteConfig.{ FetchFailed, MissingKey, WrongType }`
- `SdkError.Biometrics.{ Unavailable, Failed }`

An error reaches the app one way:
- **Returned to the caller**: `Result.failure` (`Router.go`, biometrics, remote config) or `PurchaseOutcome.Failed`.
- **Passed to `WebMYConfig.onError`** when no caller waits for it: billing connection failures, missing products, failed acknowledge/consume, a throwing `onConsumablePurchased`, remote config fetch failures, Appodeal init and show failures, a throwing `throttleConfigProvider`, `navigateWhenResumed` and review flow failures, `SdkError.Unexpected`. The default handler `logAndRecordToCrashlytics` writes to logcat and records a Crashlytics non-fatal.

Retries do not repeat reports: only the first failure of a billing reconnect series and the first remote config fetch failure go to `onError`, later attempts only log. Other errors are reported each time they happen: `ProductsNotFound` after every successful product load (app start, reconnect, ITEM_ALREADY_OWNED refresh), `AcknowledgeFailed` / `ConsumeFailed` once per retry series, so again on the next start if the purchase is still pending. Ads that fail to load (no fill) are not reported.

What still throws:
- Missing-service accessors (`WebMY.billing` before `initBilling`, etc.) throw `IllegalStateException` with a message naming the required init call.
- `SharingManager` functions (see §12).
- Invalid arguments: `initBilling` (consumables), `InterstitialThrottleConfig` → `IllegalArgumentException`.

---

## 16. Onboarding

Extend `BaseOnboardingViewModel` (`us.webmy.core.presentation`):
```kotlin
class MyOnboardingViewModel : BaseOnboardingViewModel<MyPage>(
    onboardingShownPreferences = WebMY.onboardingPreferences,
) {
    override val onboardingModels: List<MyPage> = listOf(
        MyPage(title = "Welcome"),
        MyPage(title = "Features"),
    )

    override fun navigateNext() {
        navigateTo(Navigation.Root(HomeKey))
    }
}

data class MyPage(val title: String)
```

Starts on the first page. `currentPage: StateFlow<Int>` is the shown index (bind the pager to it), `currentItem: Flow<T>` the shown model. Call `onItemSelected(page)` when the user swipes. `onNextClick()` goes to the next page or, on the last one, calls `onCloseClick()`, which sets the shown-flag and calls `navigateNext()`. No analytics events are sent; log them in your subclass if needed.

---

## 17. Building a new feature — quick checklist

When implementing a new screen in a consumer app:

1. **Declare a `NavKey`** — a data class/object carrying the screen's arguments.
2. **Create a composable screen** and a ViewModel extending `BaseViewModel`. Pull SDK services via `WebMY.<accessor>`; navigation via `navigateTo(...)`.
3. **Register the entry** in `MainActivity.screens()`: `entry<MyKey> { key -> MyScreen(key) }`.
4. **Open it from elsewhere:** `navigateTo(screen(MyKey(...)))`.

When implementing a paywall:
1. Decide layout: single offer (`BaseOfferPaywallViewModel`) or plan list (`BasePlanListPaywallViewModel`).
2. Build config (`OfferPaywallConfig` / `PlanListPaywallConfig`).
3. Subclass the base, passing `paywallPlace`, the config, `WebMY.billing` + `WebMY.analytics` to the super constructor.
4. Bind UI to `offerUiStateFlow` / `paywallUiState`, plus `purchaseState` and `billingState`.
5. Call `onContinueClick()` from the CTA.

When adding ad gating:
1. Use `WebMY.displayAd`.
2. Call `showInterstitial` / `showBanner` from the ViewModel; call the suspend `showReward` in `viewModelScope` and grant by its `RewardResult`.
3. Start Appodeal with `WebMY.ads.init(canShowConsentForm = false)` on app start and `true` on the "watch ad" tap (§7). Bind the button to `rewardReady(placement)` only if it does not have to open the consent form.
4. Premium check + throttle are handled internally.

---

## 18. Common gotchas

- **`WebMY.application` or any accessor before `init()`** → `IllegalStateException`. Always init in `Application.onCreate`.
- **`WebMY.theme` / `WebMY.router` before `installUi()`** → `IllegalStateException("UI services not installed...")`.
- **`WebMY.billing` / `WebMY.premium` before `initBilling()`** → `IllegalStateException("Billing is not initialized...")`.
- **`initAds` before `initBilling`** → `IllegalStateException("initAds requires billing...")`. Call `initBilling` even with empty product sets if you want ads.
- **`initAds` unavailable with `:core-monetization-billing`** → that module has no ad SDKs. `initBilling`/`initApphud` are available in both monetization modules.
- **`BillingManager.purchase()` while `state` is not `Ready`** → returns `PurchaseOutcome.Failed("Billing is not connected")`. Await `awaitInitialized()` or observe `state`.
- **`WebMY.remoteConfig` throws** → `remoteConfigUpdateInterval` is `null` in `WebMYConfig`. Pass any non-null `Duration` to enable.
- **Biometrics on non-`FragmentActivity`** → `Result.failure(SdkError.NotSupported)`. Use `WebmyActivity` or another `FragmentActivity` subclass.
- **`consumableProductIds` not subset of `oneTimeProductIds`, or consumables without `onConsumablePurchased`** → `initBilling` throws `IllegalArgumentException`.
- **Consumable delivered on `PurchaseOutcome.Success`** → wrong: deliver only in `onConsumablePurchased`, otherwise purchases completed later are lost.
- **Calling any init function twice** (`init`, `installUi`, `initBilling`, `initApphud`, `initAds`) → the second call is a no-op with `Log.w("WebMY", ...)`.
- **No ads at all** → `WebMY.ads.init(...)` was not called after `initAds`, or it returned `false`: with `canShowConsentForm = false` that means the consent form is needed or the phone is offline.
- **`No value passed for parameter 'canShowConsentForm'` after upgrading to 1.1.5** → see "Migration from 1.1.4 to 1.1.5" in `README.md`.
- **No events in Amplitude or Firebase from a debug build** → expected: `isDebug = BuildConfig.DEBUG` turns analytics off. Test events on a release build.
- **`No value passed for parameter 'isDebug'` after upgrading to 1.1.2** → pass `isDebug = BuildConfig.DEBUG` to `WebMYConfig`.
- **Imports fail after upgrading from 0.x** → packages were flattened in 1.0.0; see the migration table in `README.md`.
- **Compile errors after upgrading from 1.0.x** (`Navigation.Auth`, `originProperty`, `grantWhenPremium`, `OnboardingModel`, `Product.Subscription.offerToken`, `AuthenticationCancelledException`) → 1.1.0 changed these APIs; follow "Migration from 1.0.x to 1.1.0" in `README.md`, including its behavior changes.

---

## 19. Versioning

This document is **versioned with the SDK**. To pin docs to a specific SDK version:
```
https://raw.githubusercontent.com/WebMY-Studio/core-sdk-android/1.1.5/AGENTS.md
```
Or `main` for the latest:
```
https://raw.githubusercontent.com/WebMY-Studio/core-sdk-android/main/AGENTS.md
```

If you (the AI agent) detect that the consumer's `implementation("com.github.WebMY-Studio.core-sdk-android:core:X.Y.Z")` version doesn't match this doc's API, fetch the matching version explicitly. If the app still passes `koinMode` or `extraModules`, it is on 0.x. If it uses `Navigation.Auth`, `originProperty`, `grantWhenPremium` or `OnboardingModel`, it is on 1.0.x; to move it to 1.1.0, follow "Migration from 1.0.x to 1.1.0" in `README.md`.
