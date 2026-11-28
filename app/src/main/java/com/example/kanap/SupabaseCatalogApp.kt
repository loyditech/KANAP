package com.example.kanap

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Live configuration is opt-in; an unconfigured build stays explicitly in demo mode. */
@Composable
internal fun SupabaseCatalogApp() {
    val settings = remember {
        if (BuildConfig.SUPABASE_URL.isBlank() || BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) null
        else SupabaseSettings(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
    }
    val api = remember(settings) { settings?.let { SupabaseApi(it) } }
    val context = LocalContext.current
    val cache = remember { context.getSharedPreferences("kanap_catalog_cache", 0) }
    var catalog by remember { mutableStateOf<List<MealListing>?>(settings?.let {
        runCatching { parseCatalog(cache.getString(it.url, null) ?: return@runCatching null, it.url) }.getOrNull()
    }) }
    var cached by remember { mutableStateOf(catalog != null) }
    var loading by remember { mutableStateOf(settings != null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var reportMealId by rememberSaveable { mutableStateOf<String?>(null) }
    // Tokens stay in process memory; no token is stored in saved state, preferences, logs or backups.
    var session by remember { mutableStateOf<ReportSession?>(null) }
    LaunchedEffect(settings, retry) {
        if (settings == null || api == null) return@LaunchedEffect
        loading = true
        try {
            val raw = api.fetchCatalog()
            val parsed = parseCatalog(raw, settings.url)
            cache.edit { putString(settings.url, raw) }
            catalog = parsed; cached = false; failed = false
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true; cached = catalog != null }
        finally { loading = false }
    }
    val currentCatalog = if (settings == null) sampleMeals else catalog
    if (currentCatalog == null) {
        CatalogMessage(loading, failed) { retry++ }
    } else {
        Column(Modifier.fillMaxSize()) {
            if (settings != null) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (currentCatalog.isEmpty() && !loading) "Showing bundled listings · no published meals" else stringResource(if (loading) R.string.catalog_refreshing else if (cached || failed) R.string.catalog_cached else R.string.catalog_connected),
                        modifier = Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall)
                    if (!loading) TextButton(onClick = { retry++ }) { Text(stringResource(R.string.refresh_catalog)) }
                }
            }
            Box(Modifier.weight(1f).then(if (settings != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
                CompositionLocalProvider(LocalCatalog provides CatalogEnvironment(currentCatalog, settings == null, cached,
                    { reportMealId = it.id })) { KanapApp(collected = true) }
            }
        }
    }
    reportMealId?.let { id -> currentCatalog?.find { it.id == id }?.let { meal ->
        CommunityReportDialog(meal, api, session, { session = it }, { reportMealId = null })
    } }
}

@Composable
private fun CatalogMessage(loading: Boolean, failed: Boolean, onRetry: () -> Unit) {
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.kanap_icon), null, Modifier.size(80.dp))
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(if (loading) R.string.catalog_loading else R.string.catalog_failed))
            if (loading) CircularProgressIndicator(Modifier.padding(top = 16.dp))
            if (failed) Button(onClick = onRetry, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.retry_map)) }
        }
    }
}

@Composable
internal fun ReportSignInNotice(onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.report_title)) },
        text = { Text(stringResource(R.string.report_setup_needed)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
}
