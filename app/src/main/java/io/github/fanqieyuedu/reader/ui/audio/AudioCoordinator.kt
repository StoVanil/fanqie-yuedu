package io.github.fanqieyuedu.reader.ui.audio

import android.content.Context
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.fanqieyuedu.reader.bridge.RustCoreRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.reader_core.BookSummary
import uniffi.reader_core.TtsSentence
import java.util.Locale

enum class AudioEngineMode(val label: String) {
    SYSTEM_TTS("系统朗读 TTS"),
    EXO_MEDIA("音频流 / 本地有声书"),
}

enum class SleepTimerOption(val label: String, val minutes: Int) {
    OFF("关闭", 0),
    MIN_15("15 分钟", 15),
    MIN_30("30 分钟", 30),
    MIN_45("45 分钟", 45),
    MIN_60("60 分钟", 60),
    END_OF_CHAPTER("本章结束", -1),
}

data class ActiveSpeechSpan(
    val bookId: String,
    val chapterIndex: Int,
    val sentenceIndex: Int,
    val charStart: Int,
    val charEnd: Int,
    val text: String,
)

data class AudioUiState(
    val mode: AudioEngineMode = AudioEngineMode.SYSTEM_TTS,
    val isPlaying: Boolean = false,
    val bookId: String? = null,
    val bookTitle: String = "",
    val chapterIndex: Int = 0,
    val totalChapters: Int = 0,
    val chapterTitle: String = "",
    val currentSentenceIndex: Int = 0,
    val sentences: List<TtsSentence> = emptyList(),
    val speechRate: Float = 1.0f,
    val selectedVoiceName: String? = null,
    val availableVoices: List<String> = emptyList(),
    val sleepTimer: SleepTimerOption = SleepTimerOption.OFF,
    val remainingSleepSeconds: Int = 0,
    val mediaTitle: String = "",
    val mediaPositionMs: Long = 0L,
    val mediaDurationMs: Long = 0L,
    val ttsReady: Boolean = false,
    val statusMessage: String? = null,
) {
    val hasActiveSession: Boolean
        get() = bookId != null || mediaTitle.isNotBlank()
}

/**
 * Unified dual-engine coordinator:
 * 1) System TextToSpeech driven by Rust's exact UTF-16 sentence splitter (`ActiveSpeechSpan` syncs with reader).
 * 2) Media3 ExoPlayer for local/HTTP audiobook streams (ready for Round-2 online audiobooks & HTTP-TTS).
 */
class AudioCoordinator(
    private val context: Context,
    private val repo: RustCoreRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(AudioUiState())
    val state: StateFlow<AudioUiState> = _state.asStateFlow()

    private val _activeSpeech = MutableStateFlow<ActiveSpeechSpan?>(null)
    val activeSpeech: StateFlow<ActiveSpeechSpan?> = _activeSpeech.asStateFlow()

    private var tts: TextToSpeech? = null
    private var voiceMap: Map<String, Voice> = emptyMap()
    private var currentBook: BookSummary? = null
    private var sleepJob: Job? = null
    private var mediaPollJob: Job? = null

    private val exoPlayer: ExoPlayer by lazy {
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (_state.value.mode == AudioEngineMode.EXO_MEDIA) {
                            _state.value = _state.value.copy(isPlaying = isPlaying)
                        }
                    }
                })
            }
    }

    init {
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val zhRes = engine.setLanguage(Locale.SIMPLIFIED_CHINESE)
                if (zhRes == TextToSpeech.LANG_MISSING_DATA || zhRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.getDefault())
                }
                val voices = engine.voices
                    ?.filter { it.locale.language == "zh" || it.locale.language == Locale.getDefault().language }
                    ?.sortedBy { it.name }
                    .orEmpty()
                voiceMap = voices.associateBy { it.name }
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        scope.launch {
                            onSentenceFinished()
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        scope.launch {
                            onSentenceFinished()
                        }
                    }
                })
                _state.value = _state.value.copy(
                    ttsReady = true,
                    availableVoices = voices.map { it.name },
                )
            } else {
                _state.value = _state.value.copy(
                    ttsReady = false,
                    statusMessage = "系统 TTS 初始化失败，请检查设备语音引擎",
                )
            }
        }
    }

    fun startTtsFromBook(book: BookSummary, chapterIndex: Int, charOffset: Int = 0) {
        exoPlayer.pause()
        currentBook = book
        scope.launch {
            try {
                val doc = repo.loadChapter(book.id, chapterIndex)
                val sentences = repo.getChapterSentences(book.id, chapterIndex)
                if (sentences.isEmpty()) {
                    _state.value = _state.value.copy(statusMessage = "本章没有可朗读的文字")
                    return@launch
                }
                val startIdx = sentences.indexOfFirst { it.charEnd.toInt() > charOffset }.coerceAtLeast(0)
                _state.value = _state.value.copy(
                    mode = AudioEngineMode.SYSTEM_TTS,
                    bookId = book.id,
                    bookTitle = book.title,
                    chapterIndex = chapterIndex,
                    totalChapters = book.totalChapters.toInt(),
                    chapterTitle = doc.title,
                    sentences = sentences,
                    currentSentenceIndex = startIdx,
                    isPlaying = true,
                    statusMessage = null,
                )
                speakCurrentSentence()
            } catch (e: Exception) {
                _state.value = _state.value.copy(statusMessage = e.message ?: "加载朗读章节失败")
            }
        }
    }

    fun playLocalAudioUri(uri: Uri, displayName: String) {
        stopTtsOnly()
        _activeSpeech.value = null
        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.setPlaybackSpeed(_state.value.speechRate)
        exoPlayer.prepare()
        exoPlayer.play()

        _state.value = _state.value.copy(
            mode = AudioEngineMode.EXO_MEDIA,
            mediaTitle = displayName,
            isPlaying = true,
            statusMessage = null,
        )
        startMediaPoller()
    }

    fun togglePlayPause() {
        val st = _state.value
        if (st.mode == AudioEngineMode.EXO_MEDIA) {
            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
            _state.value = st.copy(isPlaying = exoPlayer.isPlaying)
        } else {
            if (st.isPlaying) {
                stopTtsOnly()
                _state.value = st.copy(isPlaying = false)
            } else if (st.sentences.isNotEmpty()) {
                _state.value = st.copy(isPlaying = true)
                speakCurrentSentence()
            }
        }
    }

    fun skipSentence(delta: Int) {
        val st = _state.value
        if (st.mode != AudioEngineMode.SYSTEM_TTS || st.sentences.isEmpty()) return
        val next = (st.currentSentenceIndex + delta).coerceIn(0, st.sentences.lastIndex)
        _state.value = st.copy(currentSentenceIndex = next, isPlaying = true)
        speakCurrentSentence()
    }

    fun skipChapter(delta: Int) {
        val book = currentBook ?: return
        val st = _state.value
        val nextCh = st.chapterIndex + delta
        if (nextCh in 0 until st.totalChapters) {
            startTtsFromBook(book, nextCh, 0)
        }
    }

    fun seekMediaTo(positionMs: Long) {
        if (_state.value.mode == AudioEngineMode.EXO_MEDIA) {
            exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
            _state.value = _state.value.copy(mediaPositionMs = positionMs.coerceAtLeast(0L))
        }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 3.0f)
        tts?.setSpeechRate(clamped)
        exoPlayer.setPlaybackSpeed(clamped)
        _state.value = _state.value.copy(speechRate = clamped)
    }

    fun selectVoice(voiceName: String) {
        val v = voiceMap[voiceName] ?: return
        tts?.voice = v
        _state.value = _state.value.copy(selectedVoiceName = voiceName)
        if (_state.value.mode == AudioEngineMode.SYSTEM_TTS && _state.value.isPlaying) {
            speakCurrentSentence()
        }
    }

    fun setSleepTimer(option: SleepTimerOption) {
        sleepJob?.cancel()
        if (option == SleepTimerOption.OFF) {
            _state.value = _state.value.copy(sleepTimer = option, remainingSleepSeconds = 0)
            return
        }
        if (option == SleepTimerOption.END_OF_CHAPTER) {
            _state.value = _state.value.copy(sleepTimer = option, remainingSleepSeconds = -1)
            return
        }
        val totalSec = option.minutes * 60
        _state.value = _state.value.copy(sleepTimer = option, remainingSleepSeconds = totalSec)
        sleepJob = scope.launch {
            var left = totalSec
            while (left > 0) {
                delay(1000L)
                left--
                _state.value = _state.value.copy(remainingSleepSeconds = left)
            }
            pauseAll()
            _state.value = _state.value.copy(sleepTimer = SleepTimerOption.OFF, remainingSleepSeconds = 0)
        }
    }

    fun pauseAll() {
        stopTtsOnly()
        exoPlayer.pause()
        _state.value = _state.value.copy(isPlaying = false)
    }

    private fun speakCurrentSentence() {
        val st = _state.value
        val s = st.sentences.getOrNull(st.currentSentenceIndex) ?: return
        val bid = st.bookId ?: return
        _activeSpeech.value = ActiveSpeechSpan(
            bookId = bid,
            chapterIndex = st.chapterIndex,
            sentenceIndex = st.currentSentenceIndex,
            charStart = s.charStart.toInt(),
            charEnd = s.charEnd.toInt(),
            text = s.text,
        )
        tts?.setSpeechRate(st.speechRate)
        tts?.speak(s.text, TextToSpeech.QUEUE_FLUSH, null, "s_${st.chapterIndex}_${st.currentSentenceIndex}")
        scope.launch {
            runCatching {
                repo.saveAudioProgress(bid, st.chapterIndex, st.currentSentenceIndex.toLong())
            }
        }
    }

    private fun onSentenceFinished() {
        val st = _state.value
        if (!st.isPlaying || st.mode != AudioEngineMode.SYSTEM_TTS) return
        val next = st.currentSentenceIndex + 1
        if (next < st.sentences.size) {
            _state.value = st.copy(currentSentenceIndex = next)
            speakCurrentSentence()
        } else if (st.sleepTimer == SleepTimerOption.END_OF_CHAPTER) {
            _state.value = st.copy(isPlaying = false, sleepTimer = SleepTimerOption.OFF, remainingSleepSeconds = 0)
        } else {
            val book = currentBook
            if (book != null && st.chapterIndex + 1 < st.totalChapters) {
                startTtsFromBook(book, st.chapterIndex + 1, 0)
            } else {
                _state.value = st.copy(isPlaying = false)
            }
        }
    }

    private fun stopTtsOnly() {
        tts?.stop()
    }

    private fun startMediaPoller() {
        mediaPollJob?.cancel()
        mediaPollJob = scope.launch {
            while (_state.value.mode == AudioEngineMode.EXO_MEDIA) {
                _state.value = _state.value.copy(
                    mediaPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                    mediaDurationMs = exoPlayer.duration.coerceAtLeast(0L),
                )
                delay(500L)
            }
        }
    }

    fun release() {
        sleepJob?.cancel()
        mediaPollJob?.cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
        exoPlayer.release()
    }
}
