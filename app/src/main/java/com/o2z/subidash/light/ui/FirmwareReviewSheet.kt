package com.o2z.subidash.light.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.rom.*

@Composable
internal fun FirmwareComparePicker(
    doc: RomDocument, images: List<RomImage>, editable: Boolean,
    dismiss: () -> Unit, choose: (ReviewMode, RomImage?) -> Unit,
) {
    var mode by remember { mutableStateOf(ReviewMode.FILES) }
    CarSheet(dismiss, 580.dp, scroll = true) {
        T("Сравнить", 18.sp, weight = FontWeight.Bold)
        T(I18n.raw(doc.image.name + " · " + doc.image.hash.take(12)), 14.sp, C.Sub)
        if (editable) Chip(ReviewMode.WORKING.title, false, { choose(ReviewMode.WORKING, null) })
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (item in listOf(ReviewMode.FILES, ReviewMode.VERSION)) {
                Chip(item.title, mode == item, { mode = item })
            }
        }
        T(if (mode == ReviewMode.VERSION) "Выберите ранее сохранённую копию из библиотеки" else "Выберите второй BIN", 14.sp)
        if (images.size < 2) T("Сначала добавьте второй BIN в библиотеку", 14.sp, C.Sub)
        for (file in images) if (file.hash != doc.image.hash) {
            Panel(Modifier.fillMaxWidth().clickable { choose(mode, file) }) {
                T(I18n.raw(file.name), 15.sp)
                T(I18n.raw("${file.size} B · SHA-256 ${file.hash.take(12)}"), 13.sp, C.Sub)
            }
        }
        Chip("Назад", false, dismiss)
    }
}

@Composable
internal fun FirmwareReviewSheet(doc: RomDocument, review: FirmwareReview, dismiss: () -> Unit,
    save: () -> Unit, keep: () -> Unit, repair: () -> Unit) {
    val diff = review.diff
    CarSheet(dismiss, 680.dp) {
        Row(Modifier.fillMaxWidth()) {
            T(review.mode.title, 17.sp, Modifier.weight(1f), weight = FontWeight.Bold)
            Chip("Назад", false, dismiss)
        }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                T(I18n.raw(doc.image.name + " · " + doc.image.hash.take(12) + " → " + review.name), 15.sp)
                T(I18n.raw(tr("Изменено байтов") + " · " + diff.byteCount), 16.sp, C.Violet)
                review.audit?.let { FileAuditDetails(it) }
                if (review.mode == ReviewMode.PREVIEW) {
                    T("Предпросмотр в памяти. Файл не создан.", 14.sp, C.Sub)
                    if (review.checksum != null && diff.unknownBytes == 0) {
                        T("После проверки сохранённой копии редактор закроется.", 14.sp, C.Sub)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Сохранить в библиотеку", true, keep)
                            Chip("Сохранить в файл", false, save)
                        }
                    } else {
                        T("Не удалось подтвердить контрольную сумму ROM", 14.sp, C.Orange)
                        if (doc.checksum == "BAD") Chip("Исправить сумму в копии", false, repair)
                    }
                }
                if (review.mode == ReviewMode.VERSION) T("Связь с оригиналом не подтверждена", 14.sp, C.Orange)
                if (review.checksum != null) {
                    T(I18n.raw(tr("Контрольная сумма ЭБУ") + " · ${doc.checksum} → ${review.checksum}"), 14.sp,
                        if (review.checksum == "OK") C.Text else C.Orange)
                }
                if (!diff.compatible) T("Разные или неполные определения. Показаны только байты.", 14.sp, C.Orange)
                if (diff.checksumBytes > 0) T(I18n.raw(tr("Байты контрольной суммы") + " · " + diff.checksumBytes))
                if (diff.unknownBytes > 0) T(I18n.raw(tr("Неизвестные байты") + " · " + diff.unknownBytes), 14.sp, C.Orange)
                if (diff.tables.isNotEmpty()) T(I18n.raw(tr("Изменённые таблицы") + " · " + diff.tables.joinToString()))
                if (diff.truncated) T("Показаны первые 512 отличий. Счётчик учитывает весь файл.", 13.sp, C.Sub)
            }
            items(diff.differences) { change ->
                val label = when (change.part) {
                    RomPart.CELLS -> "${change.table} · X ${change.column + 1} · Y ${change.row + 1}"
                    RomPart.X -> "${change.table} · X ${change.column + 1}"
                    RomPart.Y -> "${change.table} · Y ${change.row + 1}"
                    null -> tr(if (change.checksum) "Байты контрольной суммы" else "Неизвестные байты")
                }
                val range = change.addresses
                val address = "0x" + range.first.toString(16) +
                    if (range.first == range.last) "" else "–0x" + range.last.toString(16)
                Panel(Modifier.fillMaxWidth()) {
                    T(I18n.raw("$label · $address"), 13.sp, C.Sub)
                    T(I18n.raw("${change.before} → ${change.after}"), 15.sp)
                }
            }
        }
    }
}

@Composable
private fun FileAuditDetails(audit: FileAudit) {
    T("Проверка пары BIN", 16.sp, weight = FontWeight.Bold)
    val model = audit.model
    if (model != null && FileWarning.LENGTH !in audit.warnings) {
        T(I18n.raw(model.chip + " · " + tr("Изменено областей вне загрузчика") + " · " + audit.changedRegions), 14.sp)
    }
    for (warning in audit.warnings) {
        val text = when (warning) {
            FileWarning.PROFILE -> "Не подтверждён общий профиль обоих файлов."
            FileWarning.LENGTH -> "Размеры файлов различаются или не соответствуют профилю."
            FileWarning.IDENTITY -> "Не совпадают версии ROM или определения XML."
            FileWarning.CHECKSUM -> "Контрольная сумма BIN не подтверждена."
            FileWarning.CHECKSUM_LAYOUT -> "Изменились области проверки контрольной суммы."
            FileWarning.BOOT -> "Изменены первые 32 КиБ с загрузчиком."
            FileWarning.BLANK_REGION -> "Во втором файле целая область стала пустой."
            FileWarning.BLANK_END -> "Второй файл заканчивается стёртым словом."
            FileWarning.OUTSIDE_TABLES -> "Есть изменения вне известных таблиц и контрольных сумм."
            FileWarning.UNCHANGED -> "Файлы совпадают побайтово."
        }
        T(text, 14.sp, if (warning == FileWarning.UNCHANGED) C.Sub else C.Orange)
    }
    T("Сравнение файлов не подтверждает совместимость с блоком.", 14.sp, C.Sub)
}

@Composable
internal fun FirmwareCopyResult(hash: String, check: CopyCheck, close: () -> Unit) {
    CarSheet(close, 540.dp, scroll = true) {
        T(if (check.identical) "Файлы совпадают побайтово." else "Копия отличается от файла в библиотеке.",
            17.sp, if (check.identical) C.Green else C.Orange, weight = FontWeight.Bold)
        T("В библиотеке", 14.sp, C.Sub)
        T(I18n.raw("SHA-256 · " + hash), 14.sp)
        T("Выбранный файл", 14.sp, C.Sub)
        T(I18n.raw(check.size.toString() + " B · SHA-256 " + check.hash), 14.sp)
        check.first?.let { first ->
            T(I18n.raw(tr("Изменено байтов") + " · " + check.differences), 15.sp)
            T(I18n.raw(tr("Первое отличие") + " · 0x" + first.toString(16)), 15.sp)
        }
        T("Сверены только файлы. Источник копии и содержимое памяти ЭБУ не проверялись.", 14.sp, C.Sub)
        Chip("Закрыть", false, close)
    }
}
