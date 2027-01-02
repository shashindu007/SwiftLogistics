import { useEffect } from 'react'

const TONES = [0, 0.35, 0.7]

let audio: AudioContext | undefined

/** A browser plays a sound only after the user has touched the page. So each touch makes the sound ready. */
function prepareSound() {
  if (typeof AudioContext === 'undefined') {
    return
  }
  audio ??= new AudioContext()
  audio.resume()
}

/** Vibrates and beeps when there is a new message. An iPhone cannot vibrate for a website, so it only beeps. */
export function useAlarm(message: string | undefined) {
  useEffect(() => {
    document.addEventListener('pointerdown', prepareSound)
    return () => document.removeEventListener('pointerdown', prepareSound)
  }, [])

  useEffect(() => {
    if (message) {
      navigator.vibrate?.([300, 150, 300])
      beep()
    }
  }, [message])
}

function beep() {
  if (!audio) {
    return
  }
  for (const start of TONES) {
    const tone = audio.createOscillator()
    tone.frequency.value = 880
    tone.connect(audio.destination)
    tone.start(audio.currentTime + start)
    tone.stop(audio.currentTime + start + 0.2)
  }
}
