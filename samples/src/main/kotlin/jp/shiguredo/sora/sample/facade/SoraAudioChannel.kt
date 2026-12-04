package jp.shiguredo.sora.sample.facade

import android.content.Context
import android.media.MediaRecorder
import android.os.Handler
import jp.shiguredo.sora.sample.option.SoraRoleType
import jp.shiguredo.sora.sdk.channel.SoraCloseEvent
import jp.shiguredo.sora.sdk.channel.SoraMediaChannel
import jp.shiguredo.sora.sdk.channel.data.ChannelAttendeesCount
import jp.shiguredo.sora.sdk.channel.option.SoraAudioOption
import jp.shiguredo.sora.sdk.channel.option.SoraMediaOption
import jp.shiguredo.sora.sdk.error.SoraErrorReason
import jp.shiguredo.sora.sdk.util.SoraLogger
import org.webrtc.AudioTrack
import org.webrtc.MediaStream

class SoraAudioChannel(
    private val context: Context,
    private val handler: Handler,
    private val signalingEndpoint: String? = null,
    private val signalingEndpointCandidates: List<String> = emptyList(),
    private val channelId: String,
    private val dataChannelSignaling: Boolean? = null,
    private val ignoreDisconnectWebSocket: Boolean? = null,
    private val signalingMetadata: Any? = "",
    private var roleType: SoraRoleType,
    private var audioCodec: SoraAudioOption.Codec = SoraAudioOption.Codec.DEFAULT,
    private val audioBitRate: Int? = null,
    private val audioStereo: Boolean = false,
    private var listener: Listener?,
) {
    companion object {
        private val TAG = SoraAudioChannel::class.simpleName
    }

    interface Listener {
        fun onConnect(channel: SoraAudioChannel) {}

        fun onClose(channel: SoraAudioChannel) {}

        fun onError(
            channel: SoraAudioChannel,
            reason: SoraErrorReason,
            message: String,
        ) {}

        fun onAttendeesCountUpdated(
            channel: SoraAudioChannel,
            attendees: ChannelAttendeesCount,
        ) {}
    }

    private val channelListener =
        object : SoraMediaChannel.Listener {
            override fun onConnect(mediaChannel: SoraMediaChannel) {
                SoraLogger.d(
                    TAG,
                    "[audio_channel] @onConnect contactSignalingEndpoint:${mediaChannel.contactSignalingEndpoint} " +
                        "connectedSignalingEndpoint:${mediaChannel.connectedSignalingEndpoint}",
                )
                handler.post { listener?.onConnect(this@SoraAudioChannel) }
            }

            override fun onClose(
                mediaChannel: SoraMediaChannel,
                closeEvent: SoraCloseEvent,
            ) {
                SoraLogger.d(TAG, "[audio_channel] @onClose $closeEvent")
                disconnect()
            }

            override fun onError(
                mediaChannel: SoraMediaChannel,
                reason: SoraErrorReason,
                message: String,
            ) {
                SoraLogger.d(TAG, "[audio_channel] @onError [$reason]: $message")
                handler.post { listener?.onError(this@SoraAudioChannel, reason, message) }
                disconnect()
            }

            override fun onAddLocalStream(
                mediaChannel: SoraMediaChannel,
                ms: MediaStream,
            ) {
                SoraLogger.d(TAG, "[audio_channel] @onAddLocalStream")
                if (ms.audioTracks.size > 0) {
                    localAudioTrack = ms.audioTracks[0]
                }
            }

            override fun onAttendeesCountUpdated(
                mediaChannel: SoraMediaChannel,
                attendees: ChannelAttendeesCount,
            ) {
                SoraLogger.d(TAG, "[audio_channel] @onAttendeesCountUpdated")
                handler.post { listener?.onAttendeesCountUpdated(this@SoraAudioChannel, attendees) }
            }
        }

    private var mediaChannel: SoraMediaChannel? = null
    private var localAudioTrack: AudioTrack? = null

    private var closed = false

    fun connect() {
        val mediaOption =
            SoraMediaOption().apply {
                if (roleType.hasUpstream()) {
                    enableAudioUpstream()
                }

                if (roleType.hasDownstream()) {
                    enableAudioDownstream()
                }

                audioCodec = this@SoraAudioChannel.audioCodec
                audioBitrate = this@SoraAudioChannel.audioBitRate

                // 送信音声のみステレオにする。受信の useStereoOutput は変更しない
                if (audioStereo) {
                    audioOption =
                        SoraAudioOption().apply {
                            // ステレオで送信するため、ビデオチャットの既存実装に合わせて
                            // AGC を無効化する
                            audioProcessingAutoGainControl = false

                            // 音声ソースの既定値 VOICE_COMMUNICATION ではなく、端末のマイクから
                            // 離れたときの影響が小さい CAMCORDER を利用する
                            audioSource = MediaRecorder.AudioSource.CAMCORDER

                            // 2 チャネルで送信するには、Sora の offer の Opus fmtp に stereo=1 が
                            // 含まれている必要がある (Sora の opus_param_stereo、既定 true)
                            useStereoInput = true
                        }
                }
            }

        mediaChannel =
            SoraMediaChannel(
                context = context,
                signalingEndpoint = signalingEndpoint,
                signalingEndpointCandidates = signalingEndpointCandidates,
                channelId = channelId,
                dataChannelSignaling = dataChannelSignaling,
                ignoreDisconnectWebSocket = ignoreDisconnectWebSocket,
                signalingMetadata = signalingMetadata,
                mediaOption = mediaOption,
                listener = channelListener,
            )

        mediaChannel!!.connect()
    }

    fun disconnect() {
        mediaChannel?.disconnect()
        mediaChannel = null
        if (!closed) {
            closed = true
            handler.post {
                listener?.onClose(this@SoraAudioChannel)
                localAudioTrack = null
            }
        }
    }

    fun dispose() {
        disconnect()
        listener = null
    }
}
