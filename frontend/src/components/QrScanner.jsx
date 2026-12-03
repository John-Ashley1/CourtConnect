import { useEffect, useRef, useState } from 'react'
import Button from './Button'
import Icon from './Icon'

/**
 * Camera QR scanner (FR-028). Opens the back camera, reads frames into a canvas and decodes them with jsQR
 * (loaded only when the camera starts). Calls onCode(text) once and stops. Nothing is uploaded: decoding happens
 * in the browser. Cameras need HTTPS (or localhost); every failure has a message and the typed code still works.
 */
export default function QrScanner({ onCode, disabled }) {
  const videoRef = useRef(null)
  const canvasRef = useRef(null)
  const streamRef = useRef(null)
  const timerRef = useRef(null)
  const [state, setState] = useState('idle') // idle | starting | scanning | error
  const [error, setError] = useState('')

  const stop = () => {
    clearTimeout(timerRef.current)
    streamRef.current?.getTracks().forEach((t) => t.stop())
    streamRef.current = null
    if (videoRef.current) videoRef.current.srcObject = null
  }
  useEffect(() => stop, [])

  const start = async () => {
    setError('')
    if (!window.isSecureContext || !navigator.mediaDevices?.getUserMedia) {
      setState('error')
      setError('The camera only works on a secure (https) address. Type the code instead.')
      return
    }
    setState('starting')
    try {
      const [{ default: jsQR }, stream] = await Promise.all([
        import('jsqr'),
        navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false }),
      ])
      streamRef.current = stream
      const video = videoRef.current
      video.srcObject = stream
      await video.play()
      setState('scanning')
      const tick = () => {
        if (!streamRef.current) return
        const v = videoRef.current, c = canvasRef.current
        if (v.readyState >= 2 && v.videoWidth) {
          // Decode a scaled-down frame: fast enough for phones, sharp enough for a QR on a screen.
          const scale = Math.min(1, 640 / v.videoWidth)
          c.width = Math.round(v.videoWidth * scale); c.height = Math.round(v.videoHeight * scale)
          const ctx = c.getContext('2d', { willReadFrequently: true })
          ctx.drawImage(v, 0, 0, c.width, c.height)
          const img = ctx.getImageData(0, 0, c.width, c.height)
          const found = jsQR(img.data, img.width, img.height, { inversionAttempts: 'dontInvert' })
          if (found?.data) { stop(); setState('idle'); onCode(found.data); return }
        }
        timerRef.current = setTimeout(tick, 200)
      }
      tick()
    } catch (ex) {
      stop()
      setState('error')
      setError(ex?.name === 'NotAllowedError' ? 'Camera permission was denied. Allow the camera in your browser settings, or type the code instead.'
        : ex?.name === 'NotFoundError' || ex?.name === 'OverconstrainedError' ? 'No camera was found on this device. Type the code instead.'
        : ex?.name === 'NotReadableError' ? 'The camera is being used by another app. Close it and try again, or type the code.'
        : 'The camera couldn’t start. Type the code instead.')
    }
  }

  const cancel = () => { stop(); setState('idle') }
  const live = state === 'starting' || state === 'scanning'

  return (
    <div className="qr-scan">
      <div className={'qr-view' + (live ? ' on' : '')}>
        <video ref={videoRef} muted playsInline aria-label="Camera preview" />
        {live && <span className="qr-frame" aria-hidden="true" />}
        {!live && <div className="qr-idle"><Icon name="camera" size={32} /><span>Point the camera at the player’s QR code</span></div>}
      </div>
      <canvas ref={canvasRef} hidden />
      <p className="sr-only" role="status">{state === 'scanning' ? 'Camera on. Scanning for a QR code.' : ''}</p>
      {error && <p className="ferr" role="alert">{error}</p>}
      <div className="row-wrap mt-12">
        {live
          ? <Button variant="sec" icon="close" onClick={cancel}>Stop camera</Button>
          : <Button icon="camera" onClick={start} disabled={disabled}>{state === 'error' ? 'Try the camera again' : 'Scan with camera'}</Button>}
      </div>
    </div>
  )
}
