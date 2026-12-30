package cn.kindyear.kwatermarkcam.feature.about

import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.kindyear.kwatermarkcam.BuildConfig
import cn.kindyear.kwatermarkcam.R
import cn.kindyear.kwatermarkcam.R.drawable as Art
import cn.kindyear.kwatermarkcam.core.designsystem.*
import kotlinx.coroutines.launch

@Composable
fun AboutScreen(page: String, navigate: (String) -> Unit, back: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val linkFailed = stringResource(R.string.about_open_failed)

    fun open(url: String) {
        try {
            uriHandler.openUri(url)
        } catch (e: Exception) {
            Log.w("AboutScreen", "Unable to open project link", e)
            scope.launch { snackbar.showSnackbar(linkFailed) }
        }
    }
    val repo = "https://github.com/kindyear/KWatermarkCam"
    val title =
        when (page) {
            "licenses" -> stringResource(R.string.journal_about_licenses)
            "license-text" -> stringResource(R.string.journal_about_full)
            else -> stringResource(R.string.about)
        }
    Box(Modifier.fillMaxSize()) {
        JournalPage(title, back) {
            when (page) {
                "license-text" -> LicenseText()
                "licenses" -> {
                    Entry(
                        Art.lucide_book_open,
                        "GNU GPL v3",
                        "GPL-3.0-only · © 2026 KINDYEAR",
                        hero = true,
                    )
                    Entry(
                        Art.lucide_file_text,
                        stringResource(R.string.journal_about_app_license),
                        stringResource(R.string.licenses_body),
                    )
                    Entry(
                        Art.lucide_book_open,
                        stringResource(R.string.journal_about_full),
                        stringResource(R.string.journal_about_license_hint),
                    ) {
                        navigate("license-text")
                    }
                }
                else -> {

                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Image(
                            painterResource(Art.ic_app),
                            stringResource(R.string.app_logo),
                            Modifier.size(88.dp),
                        )
                        Text(
                            "KWatermarkCam",
                            Modifier.padding(top = 14.dp),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        )
                        Text(
                            stringResource(
                                R.string.about_version_detail,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE,
                            ),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            stringResource(R.string.journal_initialpermissions_tagline),
                            Modifier.padding(top = 22.dp),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            stringResource(R.string.journal_about_intro),
                            Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Entry(
                        Art.lucide_external_link,
                        stringResource(R.string.about_source),
                        stringResource(R.string.about_source_summary),
                        end = { Glyph(Art.lucide_external_link, size = 16) },
                    ) {
                        open(repo)
                    }
                    Entry(
                        Art.lucide_circle_help,
                        stringResource(R.string.journal_about_feedback),
                        "GitHub Issues",
                        end = { Glyph(Art.lucide_external_link, size = 16) },
                    ) {
                        open(repo + "/issues")
                    }
                    Entry(
                        Art.lucide_refresh_cw,
                        stringResource(R.string.about_releases),
                        stringResource(R.string.about_releases_summary),
                        end = { Glyph(Art.lucide_external_link, size = 16) },
                    ) {
                        open(repo + "/releases")
                    }
                    Entry(
                        Art.lucide_shield_check,
                        stringResource(R.string.journal_about_privacy),
                        stringResource(R.string.journal_about_privacy_hint),
                    ) {
                        navigate("privacy")
                    }
                    Entry(
                        Art.lucide_book_open,
                        stringResource(R.string.journal_about_licenses),
                        stringResource(R.string.journal_about_license_summary),
                    ) {
                        navigate("licenses")
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(top = 38.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(R.string.about_android),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            stringResource(R.string.about_made_by),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}
