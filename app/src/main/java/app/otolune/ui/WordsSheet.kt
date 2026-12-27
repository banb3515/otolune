package app.otolune.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.otolune.R
import app.otolune.reading.JapaneseReader
import app.otolune.reading.WordReading

/** 제목의 단어마다 읽는 법을 보여 준다. */
@Composable
fun WordsSheet(title: String) = Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
    val store = LocalPronunciation.current
    val revision by store.revision.collectAsState()
    val reading = rememberReading(title)
    val words by produceState<List<WordReading>?>(null, title, revision) { value = store.words(title) }
    Text(title, style = MaterialTheme.typography.titleLarge)
    reading?.let { Text(it, Modifier.padding(top = 2.dp, bottom = 10.dp), color = MaterialTheme.colorScheme.primary) }
    words?.forEach { WordRow(it) }
}

@Composable
private fun WordRow(word: WordReading) = Row(
    Modifier.fillMaxWidth().padding(vertical = 9.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        // 가나로만 된 단어는 이미 읽는 법이 적혀 있다.
        val kana = word.kana?.takeIf { JapaneseReader.hasKanji(word.text) }
        if (kana != null) SecondaryText(kana)
        Text(word.text, style = MaterialTheme.typography.headlineSmall)
    }
    Text(
        word.reading ?: stringResource(R.string.words_unknown),
        Modifier.weight(1f),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}
