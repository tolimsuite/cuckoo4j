package cn.tolim.cuckoo4j.contract.intent;

/**
 * Requested audio format and voice settings.
 */
public record AudioFormat(
        String container,
        int sampleRate,
        int channels,
        String voiceId,
        String emotion,
        double speed) {

    public AudioFormat {
        container = container == null || container.isBlank() ? "wav" : container.toLowerCase();
        if (sampleRate <= 0) {
            throw new IllegalArgumentException("sampleRate must be positive");
        }
        if (channels <= 0) {
            throw new IllegalArgumentException("channels must be positive");
        }
        if (speed <= 0 || !Double.isFinite(speed)) {
            throw new IllegalArgumentException("speed must be a positive finite number");
        }
        voiceId = voiceId == null ? "" : voiceId.trim();
        emotion = emotion == null ? "" : emotion.trim();
    }

    public static AudioFormat wav(int sampleRate) {
        return new AudioFormat("wav", sampleRate, 1, "", "", 1.0);
    }

    public static AudioFormat mp3(int sampleRate) {
        return new AudioFormat("mp3", sampleRate, 1, "", "", 1.0);
    }

    public AudioFormat withVoice(String newVoiceId, String newEmotion) {
        return new AudioFormat(container, sampleRate, channels, newVoiceId, newEmotion, speed);
    }

    public AudioFormat withSpeed(double newSpeed) {
        return new AudioFormat(container, sampleRate, channels, voiceId, emotion, newSpeed);
    }
}