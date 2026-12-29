# WebMY Core SDK

Android SDK for shipping apps fast. One init call wires up analytics, remote config, billing, ads, biometrics, navigation, theming. Compose-first. **No DI framework required or imposed** — the SDK resolves its own services internally and exposes them through typed accessors on `WebMY`.

> 🤖 **Building with an AI agent?** Point it at [`AGENTS.md`](AGENTS.md) — full API reference written for LLMs.

---

## What's inside

| Concern | API |
|---|---|
| Single-activity host | `WebmyActivity` — pure Compose, Navigation 3 |
| Navigation | `WebMY.router` + `Navigation` sealed events |
| Analytics | `WebMY.analytics` — Amplitude + Firebase |
| Remote config | `WebMY.remoteConfig` — Firebase RC with suspend getters |
| Preferences | `WebMY.preferences` — SharedPreferences wrapper with Flows |
| Biometrics | `WebMY.biometrics` — BiometricPrompt with session caching |
| Sharing | `WebMY.sharing` — files, text, calendar events |
| Network | `WebMY.network` — Retrofit + OkHttp factory; `WebMY.httpClient` |
| Billing *(opt)* | `WebMY.billing` + `WebMY.premium` — Play Billing, subs + one-time + consumables |
| Ads *(opt)* | `WebMY.ads` + `WebMY.displayAd` — Appodeal with premium gating + interstitial throttling |
| Theming | `AppTheme` + `WebmyTheme.colors/typography/spacings` + pre-built composables |

Package layout: everything consumer-facing lives in shallow packages (`us.webmy.core.analytics`, `us.webmy.core.theme`, `us.webmy.core.components`, `us.webmy.core.navigation`, `us.webmy.core.presentation`, …). Everything under `us.webmy.core.internal.*` is implementation detail — not API, guarded by `@InternalWebmyApi`.

---

## Install

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google(); mavenCentral()
        maven("https://jitpack.io")
        maven("https://artifactory.appodeal.com/appodeal") // only with :core-monetization-ads
        maven("https://verve.jfrog.io/artifactory/verve-gradle-release/") // only with :core-monetization-ads
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.github.WebMY-Studio.core-sdk-android:core:<version>")

    // Billing + Apphud only, no ad SDKs (subscription-only apps):
    implementation("com.github.WebMY-Studio.core-sdk-android:core-monetization-billing:<version>") // optional

    // OR: Billing + Ads + Apphud + Appodeal mediation adapters:
    implementation("com.github.WebMY-Studio.core-sdk-android:core-monetization-ads:<version>") // optional
}
```

Multi-module syntax: `com.github.<User>.<Repo>:<module>:<version>`. Latest version: [JitPack](https://jitpack.io/#WebMY-Studio/core-sdk-android).

`maven("https://artifactory.appodeal.com/appodeal")` and the Verve repo (`https://verve.jfrog.io/artifactory/verve-gradle-release/`) are needed **only** with the full `:core-monetization-ads` module — `:core-monetization-billing` resolves from google/mavenCentral/jitpack alone.

> Since 1.0.0 the SDK exposes far fewer transitive compile-time dependencies: ad mediation adapters, Play Billing, Apphud, Facebook, OkHttp logging, Gson converter etc. are `implementation` details. They still ship at runtime, but if your app used one of them directly through the SDK's classpath leak, declare it explicitly now.

### Required manifest placeholders

`:core-monetization-billing` bundles the Facebook Android SDK, whose manifest entries need two placeholders. `:core-monetization-ads` needs a third one for AdMob. Declare them in the consumer app or the merge fails with `Attribute meta-data#…@value … placeholder not substituted`:

```kotlin
// app/build.gradle.kts
android {
    defaultConfig {
        manifestPlaceholders += mapOf(
            // required by :core-monetization-billing (and by :core-monetization-ads, which depends on it)
            "FACEBOOK_APP_ID" to "<your-facebook-app-id>",
            "FACEBOOK_CLIENT_TOKEN" to "<your-facebook-client-token>",

            // required by :core-monetization-ads only
            "ADMOB_APPLICATION_ID" to "<your-admob-app-id>",
        )
    }
}
```

### Meta events

The SDK logs exactly three Meta events from `:core-monetization-billing`:

| Event | Raw name | When |
|---|---|---|
| `first_open` | `first_open` (custom) | Once per install, on the first app start after `initBilling`; marked as sent only after the Facebook SDK accepted it |
| `StartTrial` | `StartTrial` | A subscription offer with a free trial phase was actually purchased (not a button tap) |
| `Purchase` | `fb_mobile_purchase` | A direct purchase without a trial, or a trial that converted to paid |

Trial conversion is detected client-side: the trial end time is persisted at `StartTrial`, and if `queryPurchases` still returns the subscription past that time on a later launch, Play has billed the user and `Purchase` is logged once. A trial cancelled before its end never produces a `Purchase`. Events carry price, currency, product id and `fb_order_id` for server-side deduplication; restored purchases are never logged.

**Disable Meta's automatic in-app purchase logging** for the app, otherwise purchases are double-counted and restored purchases are re-logged on every launch (Purchase count ends up tracking active premium users instead of transactions): Meta App Dashboard → Settings → Basic → your Android platform → turn off "Automatically log in-app purchase events". Keep general auto-logging (`AutoLogAppEventsEnabled`) on — it powers install and app-activation events.

---

## Quick start

```kotlin
class MyApp : Application() {
    override fun onCreate() {
        super.onCreate()

        WebMY.init(
            WebMYConfig(
                application = this,
                isDebug = BuildConfig.DEBUG,                        // required; debug builds send no analytics
                amplitudeKey = BuildConfig.AMPLITUDE_KEY,           // optional
                remoteConfigUpdateInterval = 1.hours,               // optional
                remoteConfigDefaults = mapOf("welcome_message" to "Hello"), // optional
                network = NetworkConfig(enableHttpLogging = BuildConfig.DEBUG),
                onError = { error -> logAndRecordToCrashlytics(error) },   // optional, this is the default
            )
        )
        WebMY.installUi(
            extraPalettes = listOf(MyAccentPalette),                // optional custom themes
        )

        // Optional add-ons
        WebMY.initBilling(                                          // connects to Play right away
            subscriptionProductIds = setOf("yearly_premium"),
            oneTimeProductIds = setOf("coins_100"),
            consumableProductIds = setOf("coins_100"),
            premiumProductIds = setOf("yearly_premium"),
            onConsumablePurchased = { purchase -> wallet.deliver(purchase) }, // required with consumables
        )
        WebMY.initAds(BuildConfig.APPODEAL_KEY)                     // requires initBilling first
        appScope.launch { WebMY.ads.init(canShowConsentForm = false) } // starts Appodeal if no consent form is needed, see Ads
    }
}

class MainActivity : WebmyActivity() {
    override fun startScreen(): NavKey = HomeKey

    override fun EntryProviderScope<NavKey>.screens() {
        entry<HomeKey> { HomeScreen() }
        entry<DetailsKey> { key -> DetailsScreen(key.id) }
    }
}
```

That's it. Grab any service as `WebMY.<accessor>` — from composables, ViewModels, or your own DI modules. If you use Koin/Hilt/whatever in the app, just bridge: `single { WebMY.billing }`.

Accessors throw with an actionable message when used before their init step:
- core accessors — after `WebMY.init(...)`
- `WebMY.theme` / `WebMY.router` / `WebMY.onboardingPreferences` — after `WebMY.installUi()`
- `WebMY.billing` / `WebMY.premium` — after `WebMY.initBilling(...)`
- `WebMY.ads` / `WebMY.displayAd` — after `WebMY.initAds(...)`

---

## Navigation

ViewModel calls `Router` synchronously through `navigateTo()`. No flow, no drops, order preserved.

```kotlin
class HomeViewModel : BaseViewModel() {
    fun onSettingsClick() = navigateTo(screen(SettingsKey("42")))
    fun onUrlClick(url: String) = navigateTo(Navigation.Browser(url))
    fun onBack() = navigateTo(Navigation.Back)
}
```

In composables: `WebMY.router.go(Navigation.Back)`.

Available events: `Screen`, `Root`, `Back`, `PopUpTo`, `Browser`, `Email`, `GooglePlay`, `RateApp`, `Finish`, `Sheet`, `DismissSheet`. Failures are `SdkError`s: `NoForegroundActivity`, `Navigation.NoAppFound` (no app for the intent), `Navigation.KeyNotInBackStack` (`PopUpTo` with an unknown key).

`navigateWhenResumed(nav)` waits until a `WebmyActivity` is resumed, then navigates; its failures go to `onError`.

Screen keys are Navigation 3 `NavKey`s — plain data classes/objects carrying their own arguments; the back stack lives in the `Router` singleton and survives configuration changes. A fresh launch of `WebmyActivity` (not a rotation) resets it to `startScreen()`; after process death the app also restarts there.

---

## Billing

```kotlin
class PaywallViewModel : BaseViewModel() {
    private val billing = WebMY.billing

    val products = billing.subscribeProducts()

    fun onBuy(productId: String) {
        viewModelScope.launch {
            when (val out = billing.purchase(productId)) {
                PurchaseOutcome.Success -> navigateTo(Navigation.Back)
                PurchaseOutcome.Pending -> showSnackbar("Pending")
                PurchaseOutcome.Cancelled -> Unit
                is PurchaseOutcome.Failed -> showError(out.error.message)
            }
        }
    }
}
```

Billing connects in `initBilling`. `billing.state` is `Connecting`, `Ready` or `Failed(error)`; a failed connection is retried in the background, `billing.retry()` retries now.

Subscriptions + non-consumables auto-`acknowledge`, with retry. Consumables are delivered through `onConsumablePurchased` from `initBilling`: right after the purchase, after a pending payment completes, and on app start for purchases not delivered earlier. Return `true` once the item is delivered; only then the SDK consumes the purchase. Deliver consumables only there, not on `PurchaseOutcome.Success`. A purchase can arrive twice, so skip known `purchaseToken`s (return `true`).

`Product.Subscription.offers` lists the base plans and offers; `billing.purchase(productId, offerToken)` buys a specific one, without `offerToken` it buys `defaultOffer` (the first one Play returned).

Pre-built paywall ViewModels in `us.webmy.core.monetization.billing.paywall`: `BaseOfferPaywallViewModel`, `BasePlanListPaywallViewModel` — subclass them and pass `paywallPlace`, your config, `WebMY.billing` and `WebMY.analytics` to the super constructor. They expose `purchaseState` (`Idle`, `InProgress`, `Pending`, `Failed`) and `billingState`; `purchaseState.messageRes` (since 1.1.1) gives a translated text for `Failed` and `Pending` to show under the purchase button; override `onPurchaseSuccess(productId)` to change what happens after a purchase (default: back). Call `onCloseClick()` from the close button and from `BackHandler`: it goes back and logs `paywall_closed` (since 1.1.3).

---

## Ads

```kotlin
class GameViewModel : BaseViewModel() {
    private val ads = WebMY.displayAd

    val watchAdAvailable: StateFlow<Boolean> = ads.rewardReady(placement = "double_coins") // false offline

    fun onLevelComplete() = ads.showInterstitial(source = "level_end")

    fun onWatchAd() = viewModelScope.launch {
        when (ads.showReward(placement = "double_coins")) {
            RewardResult.Rewarded -> grantCoins(20)
            RewardResult.NotFinished -> Unit
            RewardResult.Unavailable -> showMessage("Ad is not available, try later") // no ad loaded, offline, show failed
            RewardResult.Premium -> grantCoins(20) // premium user, no ad shown; or hide the button
        }
    }
}
```

Appodeal starts on `WebMY.ads.init(canShowConsentForm)` (since 1.1.5); without it no ad is shown. Call it twice:

- on every app start with `canShowConsentForm = false`. Outside the EEA, UK and Switzerland, or when the user has already answered the consent form, Appodeal starts and videos load in advance. Otherwise nothing starts and the call returns `false`;
- when the user taps the "watch ad" button, with `canShowConsentForm = true`. If Appodeal is not started yet, it starts, shows the form if needed, and the call returns after the form is closed. `false` means Appodeal failed to start.

```kotlin
fun onWatchAd() = viewModelScope.launch {
    if (!isOnline()) return@launch showMessage("No internet")          // offline init would wait for the network
    if (!WebMY.ads.init(canShowConsentForm = true)) return@launch showMessage("Ad is not available, try later")
    // On the first start the video is not loaded yet
    withTimeoutOrNull(10.seconds) { ads.rewardReady("double_coins").first { it } }
    when (ads.showReward(placement = "double_coins")) { /* as above */ }
}
```

The SDK does not store "the user has answered": Appodeal and Google keep the answer and ask again when it expires.

The SDK never grants a reward: `showReward` suspends until the ad is closed and reports what happened. Bind the "watch ad" button to `rewardReady(placement)` to hide or disable it while no ad is loaded. If the button also has to open the consent form, keep it enabled before Appodeal starts and wait for the video after the tap.

Premium check + interstitial throttle are built in. Skip threshold via `InterstitialThrottleConfig` passed to `WebMY.initAds(throttleConfigProvider = { ... })`; the provider's first successful result is kept for the process lifetime, a failure falls back to `InterstitialThrottleConfig.Default` and goes to `onError`.

---

## Premium check

```kotlin
class GameViewModel : BaseViewModel() {
    val premiumState: StateFlow<PremiumState> = WebMY.premium.premiumState // Unknown / Premium / Free

    suspend fun unlockLevel() {
        if (WebMY.premium.isPremium()) doIt() else navigateTo(screen(PaywallKey))
    }
}
```

Premium = a purchased product from `premiumProductIds`; empty set ⇒ any purchased non-consumable product. The last known state is stored and kept across restarts and billing errors, so `Unknown` happens only on the first launch until Play answers. `isPremium()` waits up to 2 s while the state is `Unknown`, then returns `false`.

---

## Biometrics

```kotlin
class LockViewModel : BaseViewModel() {
    fun unlock() = viewModelScope.launch {
        WebMY.biometrics.performSessionAuthentication() // skipped if authed earlier this session
            .onSuccess { navigateTo(screen(HomeKey)) }
            .onFailure { showError(it.message) }
    }
}
```

Safe to call from a ViewModel `init`: waits up to 5 s for a resumed Activity. Without a screen lock it opens the system settings and continues when the user comes back. Never throws; failures are `SdkError.Biometrics.Unavailable`, `SdkError.Biometrics.Failed` (`isCancelledByUser`), `NoForegroundActivity`, `NotSupported` (Activity is not a `FragmentActivity`; `WebmyActivity` is).

---

## Preferences

```kotlin
val prefs = WebMY.preferences

prefs.putString("user_name", "John")
prefs.stringFlow("user_name").collect { ... }
prefs.booleanFlow("dark_mode", defaultValue = false).collect { ... }

prefs.edit {
    putString("a", "1")
    putInt("b", 2)
}
```

---

## Remote config

```kotlin
val msg = WebMY.remoteConfig.getString("welcome_message").getOrElse { "Hello" }
```

Suspend; the first call waits for the first fetch attempt. If it fails, values come from the last successful fetch or from `remoteConfigDefaults`, and the fetch is retried in the background. Failures: `SdkError.RemoteConfig.MissingKey`, `SdkError.RemoteConfig.WrongType`. Enable by passing `remoteConfigUpdateInterval` in `WebMYConfig` — the accessor throws otherwise.

---

## Analytics

```kotlin
WebMY.analytics.logEvent("button_click", mapOf("screen" to "home"))  // Amplitude
WebMY.analytics.logFirebase("level_up", bundleOf("level" to 5))       // Firebase
```

Amplitude only if `amplitudeKey` passed to config; events go to the EU data center unless `amplitudeServerZone = AmplitudeServerZone.US`. Firebase requires `google-services.json` + plugin.

With `isDebug = true` (since 1.1.2) the SDK sends no analytics: Amplitude is not created even with `amplitudeKey`, and Firebase Analytics collection is turned off. This keeps fake purchases and test ads of debug builds out of the funnels and out of Google Ads conversions. Crashlytics and Remote Config work as in release. Check events on a release build.

---

## Network

```kotlin
val api: MyApi = WebMY.network.create("https://api.example.com/")
```

OkHttp client is a singleton (`WebMY.httpClient`). Add interceptors via `NetworkConfig(interceptors = listOf(MyAuth()))`.

---

## Theming

```kotlin
AppTheme {
    WebmyButton(text = "Buy", onClick = {})
    WebmyText("Hello", style = WebmyTheme.typography.bodyM, color = WebmyTheme.colors.textAndIconsPrimary)
    VerticalSpacer { spacing16 }
}
```

Light and dark palettes are built in. Custom themes: subclass `ColorsPalette`, wrap it in a `ThemePalette(id, isDark, palette)` and pass it to `WebMY.installUi(extraPalettes = listOf(...))`. Switch at runtime with `WebMY.theme.select(id)`; observe via `WebMY.theme.theme` (a `StateFlow<ThemeId>`). Selection persists across restarts.

---

## Modules

- **`:core`** — everything above except billing/ads. Single artifact, pulls Compose + Material 3 + Navigation 3 + OkHttp + Retrofit + Firebase + Amplitude.
- **`:core-monetization-billing`** — Billing + Apphud + paywalls only. No ad SDKs, no Appodeal/Verve maven repos needed. The Facebook SDK it bundles declares the `com.google.android.gms.permission.AD_ID` permission; remove it in the app manifest with `tools:node="remove"` if the app must not declare it. Opt-in.
- **`:core-monetization-ads`** — Billing + Ads + Apphud + Appodeal mediation adapters (superset of `:core-monetization-billing`). Opt-in.

Init order: `init` first; `installUi`, `initBilling`, `initApphud` in any order after it; `initAds` after `initBilling`.

---

## Error model

Failures the SDK reports are `SdkError`s (`us.webmy.core.SdkError`), grouped by area: `Navigation`, `Billing`, `Ads`, `RemoteConfig`, `Biometrics`, plus `NoForegroundActivity`, `NotSupported` and `Unexpected` (an exception caught inside an SDK coroutine instead of crashing the app).

An error reaches the app one way:
- returned to the caller: `Result.failure` (`Router.go`, biometrics, remote config), `PurchaseOutcome.Failed`;
- or, when no caller waits for it, passed to `WebMYConfig.onError`: billing connection failures, products missing in Play, failed acknowledge/consume, a throwing `onConsumablePurchased`, remote config fetch failures, Appodeal init and show failures, a throwing `throttleConfigProvider`, `navigateWhenResumed` failures, review flow failures, `SdkError.Unexpected`.

The default `onError` is `logAndRecordToCrashlytics`: logcat + Crashlytics non-fatal.

What still throws: accessors before their init call (`IllegalStateException`), invalid `initBilling` / `InterstitialThrottleConfig` arguments (`IllegalArgumentException`), and `WebMY.sharing` functions (`SdkError.NoForegroundActivity`, or `ActivityNotFoundException` when no app handles the intent).

---

## Migration from 1.1.4 to 1.1.5

`AdsManager.init()` became `suspend fun init(canShowConsentForm: Boolean): Boolean`. The old call showed the consent form right away in the EEA, UK and Switzerland. Replace it with `init(canShowConsentForm = false)` on app start and `init(canShowConsentForm = true)` on the "watch ad" tap (see [Ads](#ads)). To keep the old behavior, call `init(canShowConsentForm = true)` on app start.

## Migration from 1.1.3 to 1.1.4

Libraries are updated; the SDK API is the same. Compose 1.13.1 needs `compileSdk` 37.1, and that needs AGP 9.3.1 or newer:

```kotlin
android {
    compileSdk = 37
    compileSdkMinor = 1
}
```

## Migration from 1.1.2 to 1.1.3

`BasePaywallViewModel.onCloseClick()` logs `paywall_closed` with `paywall_place`. If the app logs `paywall_closed` itself, delete that call, otherwise each close is counted twice. To count system back too, add `BackHandler(onBack = viewModel::onCloseClick)` to the paywall screen.

## Migration from 1.1.1 to 1.1.2

`WebMYConfig` has a new required parameter `isDebug`; pass `BuildConfig.DEBUG`. Debug builds then send nothing to Amplitude and Firebase Analytics (see [Analytics](#analytics)), so a `null` Amplitude key or a `firebase_analytics_collection_enabled = false` manifest entry for debug is no longer needed.

## Migration from 1.0.x to 1.1.0

1.1.0 changes public API. Most changes fail to compile, so the compiler finds them; the ones marked "Behavior" compile but work differently.

### Init

- `WebMYConfig` got new optional parameters: `amplitudeServerZone` (default `EU`, as before), `remoteConfigDefaults`, `onError`. Pass config arguments by name: positional calls after `amplitudeKey` no longer line up.
- `initAds(appodealKey, testMode, throttleConfigProvider)`: `testMode` is new and second. `initAds(key) { ... }` still compiles; `initAds(key, { ... })` does not — name the argument.
- Behavior: a repeated `installUi` / `initBilling` / `initAds` call logs a warning and does nothing (it used to throw).
- Behavior: `initBilling` connects to Google Play right away (it used to wait for the first `WebMY.billing` / `WebMY.premium` access).

### Errors

- New `WebMYConfig.onError` receives errors no caller waits for; the default logs them and records Crashlytics non-fatals. See [Error model](#error-model).
- Removed `SdkError` subclasses: `NotImplemented`, `NoHostActivity`, `BindingMissing`, `Network.*`, `Billing.NotAcknowledged`, `Billing.Disconnected`, `Ads.LoadFailed`, `Ads.NotInitialized`. `Ads.ShowFailed(placement)` became `Ads.ShowFailed(adType)`.

### Navigation

- `Navigation.Auth.OneTime` / `Navigation.Auth.Session` are removed. Call biometrics directly:
  ```kotlin
  // 1.0.x
  navigateTo(Navigation.Auth.Session(onResult = { it.onSuccess { unlock() } }))
  // 1.1.0
  viewModelScope.launch { WebMY.biometrics.performSessionAuthentication().onSuccess { unlock() } }
  ```
- `navigateWhenResumed(nav)` returns `Unit` (was `Result<Job>`). It waits for a resumed `WebmyActivity`; failures go to `onError`.
- `ActivityProvider.bindHost()` / `requireHost()` are removed; use `current`, `requireCurrent()` or the new `resumed: StateFlow<Activity?>`.
- Behavior: `Router.go` failures are `SdkError`s: `SdkError.Navigation.NoAppFound` instead of `ActivityNotFoundException`. `PopUpTo` with a key that is not in the stack returns `failure(SdkError.Navigation.KeyNotInBackStack)` (it used to return success and do nothing). `GooglePlay` without a resumed Activity returns `failure` instead of throwing.
- Behavior: a fresh launch of `WebmyActivity` (not a rotation) resets the back stack to `startScreen()`. Before, a stack left by a finished Activity was shown again.

### Biometrics

- `AuthenticationCancelledException` is removed. Failures are `SdkError.Biometrics.Failed` (`errorCode`, `isCancelledByUser`) and `SdkError.Biometrics.Unavailable`.
- Behavior: biometrics never throw. A missing Activity or a non-`FragmentActivity` comes back as `Result.failure`. The call waits up to 5 s for a resumed Activity, so it works from a ViewModel `init`.

### Onboarding

- `OnboardingModel` is removed: delete `: OnboardingModel` and `override val index` from page models. `BaseOnboardingViewModel<T>` takes any `T`.
- `currentItem` is a `Flow<T>` (was `MutableSharedFlow<T>`) and shows the first page without an `onItemSelected` call. New `currentPage: StateFlow<Int>` for the pager.

### Remote config

- Behavior: a key with no fetched and no default value returns `failure(SdkError.RemoteConfig.MissingKey)` (it used to return `success("")`, `false` or `0`). Add such keys to `remoteConfigDefaults` or handle the failure.
- Behavior: if the first fetch fails, getters no longer wait forever; they return cached or default values.
- Behavior: `remoteConfigUpdateInterval` is applied in seconds as intended. In 1.0.x milliseconds went into a seconds field, so `1.hours` meant about 41 days between fetches.

### Billing

- Consumables: `initBilling(onConsumablePurchased = ...)` is required when `consumableProductIds` is not empty. Move item delivery from `PurchaseOutcome.Success` into it:
  ```kotlin
  // 1.0.x
  if (billing.purchase("coins_100") == PurchaseOutcome.Success) wallet.add(100)
  // 1.1.0
  WebMY.initBilling(
      oneTimeProductIds = setOf("coins_100"),
      consumableProductIds = setOf("coins_100"),
      onConsumablePurchased = { purchase ->
          if (!wallet.isDelivered(purchase.purchaseToken)) wallet.add(100 * purchase.quantity, purchase.purchaseToken)
          true
      },
  )
  ```
  It also receives purchases that 1.0.x consumed without telling the app (pending payments, app killed after payment).
- `Product.Subscription(offerToken, phases)` became `Product.Subscription(offers)`. `phases` still works and returns the phases of `defaultOffer`; `subscription.offerToken` becomes `subscription.defaultOffer.offerToken`.
- `BillingManager` has new members `state`, `retry()` and `purchase(productId, offerToken = null)`; fakes implementing it need them.
- `PremiumUseCase.isPremiumFlow` is an extension now (import `us.webmy.core.monetization.billing.isPremiumFlow`); the interface member is `premiumState: StateFlow<PremiumState>`. Fakes implement `premiumState`.
- Behavior: premium survives restarts and billing errors (stored on disk), so premium users no longer see ads while offline or before billing connects. `isPremium()` waits up to 2 s on the very first launch.
- Behavior: with an empty `premiumProductIds`, any purchased non-consumable product makes the user premium (in 1.0.x nobody was premium).

### Paywalls

- Pass `paywallPlace` as the first constructor argument and delete `override val originProperty`:
  ```kotlin
  // 1.0.x
  class MyPaywallViewModel : BasePlanListPaywallViewModel(config, WebMY.billing, WebMY.analytics) {
      override val originProperty = "onboarding"
  }
  // 1.1.0
  class MyPaywallViewModel : BasePlanListPaywallViewModel("onboarding", config, WebMY.billing, WebMY.analytics)
  ```
- `OfferUiState.getFormattedDiscount()` returns `String?` (null when the regular price is 0).
- New: `purchaseState`, `billingState`, `onPurchaseErrorShown()`, `onRetryClick()`, `onPurchaseSuccess(productId)`. Show an error from `purchaseState`: 1.0.x showed nothing on a failed purchase.
- Behavior: `BaseOfferPaywallViewModel` takes the regular (crossed-out) price from the last phase of the base plan, not the first one, so a trial phase no longer shows as the regular price.

### Ads

- Rewarded ads return a result instead of calling back:
  ```kotlin
  // 1.0.x
  ads.showReward(placement = "coins") { rewarded -> if (rewarded) grantCoins() }
  // 1.1.0
  viewModelScope.launch {
      when (ads.showReward(placement = "coins")) {
          RewardResult.Rewarded -> grantCoins()
          RewardResult.Premium -> grantCoins() // or hide the button for premium users
          RewardResult.Unavailable -> showMessage("Ad is not available, try later")
          RewardResult.NotFinished -> Unit
      }
  }
  ```
  `grantWhenPremium` is removed. Bind the "watch ad" button to the new `rewardReady(placement)`. `AdsManager.showReward` changed the same way.
- `InterstitialThrottleConfig` rejects `skipAdsAmount < 1` and `firstSkipAdsAmount < 0` with `IllegalArgumentException`. A throwing `throttleConfigProvider` no longer crashes the app: the default config is used and the error goes to `onError`.

### Other

- `EventSharing.description` is removed (it was never passed to the calendar).
- Behavior: `WebMY.preferences` now lives in the `webmy_prefs` file. Values from the old file (named after your `Application` class) are copied on the first start, then the old file is deleted. Code that opened the old file by name must use `WebMY.preferences`.
- Behavior: `:core` no longer sets `android:networkSecurityConfig`. Cleartext traffic stays blocked (the Android default since API 28); a `tools:replace` that resolved the merge conflict can be removed.

---

## Migration from 0.x

**Koin is gone.** The SDK no longer starts, loads, or exposes Koin. `KoinMode`, the `extraModules` parameter of `WebMY.init`, and `BaseViewModel : KoinComponent` are removed. Resolve SDK services via `WebMY.<accessor>`; if your app uses Koin, bridge with `single { WebMY.billing }` etc. Custom `ThemePalette`s move from `extraModules` + `named(...)` to `WebMY.installUi(extraPalettes = ...)` (for duplicate palette ids, `get` / `palette` / `isDark` use the last one, while `themes` lists both).

**Packages are flattened.** Old FQN → new FQN:

| 0.x | 1.0 |
|---|---|
| `us.webmy.core.error.SdkError` | `us.webmy.core.SdkError` |
| `us.webmy.core.ui.di.installUi` | `us.webmy.core.installUi` |
| `us.webmy.core.tools.analytics.AnalyticsManager` | `us.webmy.core.analytics.AnalyticsManager` |
| `us.webmy.core.tools.preferences.*`, `us.webmy.core.data.prefs.*` | `us.webmy.core.prefs.*` |
| `us.webmy.core.tools.biometrics.domain.BiometricsService` | `us.webmy.core.biometrics.BiometricsService` |
| `us.webmy.core.tools.remoteconfig.RemoteConfigManager` | `us.webmy.core.remoteconfig.RemoteConfigManager` |
| `us.webmy.core.tools.sharing.*` | `us.webmy.core.sharing.*` |
| `us.webmy.core.data.NetworkApiCreator` | `us.webmy.core.network.NetworkApiCreator` |
| `us.webmy.core.ui.compose.theme.*`, `us.webmy.core.ui.compose.configs.*`, `us.webmy.core.domain.model.*` | `us.webmy.core.theme.*` |
| `us.webmy.core.ui.compose.components.*.*` | `us.webmy.core.components.*` |
| `us.webmy.core.ui.presentation.base.navigator.*` | `us.webmy.core.navigation.*` |
| `us.webmy.core.ui.presentation.base.viewmodel.BaseViewModel` | `us.webmy.core.presentation.BaseViewModel` |
| `us.webmy.core.ui.single.WebmyActivity` | `us.webmy.core.presentation.WebmyActivity` |
| `...billing.tools.billing.*`, `...billing.domain.interactor.*` | `us.webmy.core.monetization.billing.*` |
| `...billing.presentation.paywall.**` | `us.webmy.core.monetization.billing.paywall.*` |
| `...ads.tools.ads.AdsManager`, `...ads.domain.*` | `us.webmy.core.monetization.ads.*` |

Implementation classes (`Real*`, `WebmyRouter`, `SheetController`, biometrics data layer, …) are now `internal` — code that referenced them must switch to the public interfaces/accessors.

---

## Gotchas

- Every init function (`init`, `installUi`, `initBilling`, `initApphud`, `initAds`) runs once and is thread-safe; a repeated call logs a warning and does nothing.
- `initAds` only registers the ads services; call `WebMY.ads.init(...)` after it to start Appodeal.
- `init` goes first. `installUi`, `initBilling`, `initApphud` work in any order after it; `initAds` needs `initBilling`.
- `initAds` requires `initBilling` first (it needs `PremiumUseCase`) and fails fast with a clear message otherwise.
- `consumableProductIds` must be a subset of `oneTimeProductIds`, and `onConsumablePurchased` is required when it is not empty.
- `RemoteConfigManager` only registered if `remoteConfigUpdateInterval` is non-null.
- Biometrics requires `FragmentActivity` (`WebmyActivity` qualifies).
- Upgrading from 1.0.x: see [Migration from 1.0.x to 1.1.0](#migration-from-10x-to-110).
- Anything under `us.webmy.core.internal.*` (marked `@InternalWebmyApi`) is not API — opting in from app code means accepting breakage without notice.

---

## License

MIT © WebMY
