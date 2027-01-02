package cn.kindyear.kwatermarkcam

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import cn.kindyear.kwatermarkcam.domain.model.PersonalCatalog
import cn.kindyear.kwatermarkcam.domain.model.CatalogText

import cn.kindyear.kwatermarkcam.ui.CustomFieldInputs
import platform.UIKit.UIViewController

object WatermarkEditor {
    val templates = PersonalCatalog().templates
    fun label(index: Int): String = CatalogText.entries[index].chinese

    fun controller(
        initialName: String,
        initialValue: String,
        save: (String, String) -> Unit,
    ): UIViewController = ComposeUIViewController {
        MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xff655400))) {
            Surface(Modifier.fillMaxSize()) {
                var name by remember { mutableStateOf(initialName) }
                var value by remember { mutableStateOf(initialValue) }
                Column(
                    Modifier.safeDrawingPadding().imePadding()
                        .verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("编辑水印", style = MaterialTheme.typography.headlineSmall)
                    CustomFieldInputs(name, value, { name = it }, { value = it }, "字段名称", "字段内容")
                    Text("留空字段内容时，该行不会显示在照片上。")
                    Button(
                        onClick = { save(name.trim(), value.trim()) },
                        enabled = name.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xffffda47), contentColor = Color.Black,
                        ),
                    ) { Text("保存并使用") }
                }
            }
        }
    }
}
