package al.car.music

object AudioTuning {
    fun bandGain(preset: String, frequencyHz: Double): Double =
        when (preset) {
            "bass" -> if (frequencyHz < 250) 4.0 else if (frequencyHz > 8000) 1.0 else 0.0
            "vocal" ->
                if (frequencyHz in 500.0..4000.0) 3.0 else if (frequencyHz < 150) -2.0 else 0.0
            "road" ->
                if (frequencyHz in 1000.0..4000.0) 2.0 else if (frequencyHz < 200) 1.0 else 0.0
            else -> 0.0
        }
}
