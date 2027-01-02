import { type PointerEvent, useRef, useState } from 'react'
import { Button } from '../ui/Button'
import { toPicture } from './picture'

/** In pixels of the picture. On the screen, it is as wide as the phone. */
const WIDTH = 800
const HEIGHT = 400

interface Props {
  recipientName: string
  busy: boolean
  onSave: (signature: Blob) => void
  onCancel: () => void
}

/** The recipient signs with a finger. Pointer events also work with a pen and a mouse. */
export function SignaturePad({ recipientName, busy, onSave, onCancel }: Props) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const [hasInk, setHasInk] = useState(false)

  function start(event: PointerEvent<HTMLCanvasElement>) {
    // The line goes on when the finger leaves the field and comes back.
    event.currentTarget.setPointerCapture(event.pointerId)
    const pen = penOf(event.currentTarget)
    pen.beginPath()
    pen.moveTo(...positionOf(event))
  }

  function draw(event: PointerEvent<HTMLCanvasElement>) {
    // A mouse also moves without a pressed button.
    if (event.buttons === 0) {
      return
    }
    const pen = penOf(event.currentTarget)
    pen.lineTo(...positionOf(event))
    pen.stroke()
    setHasInk(true)
  }

  function clear() {
    penOf(canvas.current!).clearRect(0, 0, WIDTH, HEIGHT)
    setHasInk(false)
  }

  async function save() {
    // Behind the lines, because an empty field is transparent. On a dark page, nobody could read the signature.
    const paper = penOf(canvas.current!)
    paper.globalCompositeOperation = 'destination-over'
    paper.fillStyle = 'white'
    paper.fillRect(0, 0, WIDTH, HEIGHT)
    onSave(await toPicture(canvas.current!, 'image/png'))
  }

  return (
    <div className="space-y-3">
      <p className="font-semibold">Signature of {recipientName}</p>
      <canvas
        ref={canvas}
        width={WIDTH}
        height={HEIGHT}
        aria-label="Field for the signature"
        onPointerDown={start}
        onPointerMove={draw}
        // touch-none: without it, the finger would move the page and not the pen.
        className="w-full touch-none rounded-md border-2 border-dashed border-muted bg-white"
      />
      <Button
        type="button"
        className="w-full"
        busy={busy}
        disabled={!hasInk}
        onClick={save}
      >
        Save the signature
      </Button>
      <div className="flex justify-between [&>button]:px-3 [&>button]:underline">
        <button type="button" onClick={onCancel}>
          Back
        </button>
        <button type="button" onClick={clear}>
          Start again
        </button>
      </div>
    </div>
  )
}

function penOf(canvas: HTMLCanvasElement): CanvasRenderingContext2D {
  const pen = canvas.getContext('2d')!
  pen.lineWidth = 5
  pen.lineCap = 'round'
  pen.lineJoin = 'round'
  return pen
}

/** From a position on the screen to a position in the picture. */
function positionOf(event: PointerEvent<HTMLCanvasElement>): [number, number] {
  const field = event.currentTarget.getBoundingClientRect()
  return [
    ((event.clientX - field.left) / field.width) * WIDTH,
    ((event.clientY - field.top) / field.height) * HEIGHT,
  ]
}
