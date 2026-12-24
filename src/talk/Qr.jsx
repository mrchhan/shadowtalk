import React, { useEffect, useRef, useState } from 'react';
import QRCode from 'qrcode';
import jsQR from 'jsqr';
import { parseQr } from './state.js';

/** Shows a QR code for others to scan with Shadow Talk. */
export function QrBox({ text, caption }) {
  const [src, setSrc] = useState('');
  useEffect(() => {
    let live = true;
    QRCode.toDataURL(text, { margin: 1, width: 220, color: { dark: '#070a1c', light: '#ffffff' } })
      .then((url) => { if (live) setSrc(url); })
      .catch(() => setSrc(''));
    return () => { live = false; };
  }, [text]);
  if (!src) return null;
  return (
    <figure className="st-qr">
      <img src={src} alt={caption || 'QR code'} width="220" height="220" />
      {caption && <figcaption>{caption}</figcaption>}
    </figure>
  );
}

/**
 * Scans a Shadow Talk QR code with the camera. Calls onResult({ kind, code }) once and stops.
 * The camera is only on while this is open.
 */
export function QrScanner({ onResult, onClose }) {
  const video = useRef(null);
  const [error, setError] = useState('');
  const result = useRef(onResult);
  result.current = onResult;

  useEffect(() => {
    let stream = null;
    let timer = null;
    let done = false;
    const canvas = document.createElement('canvas');
    const ctx = canvas.getContext('2d', { willReadFrequently: true });

    const look = () => {
      const v = video.current;
      if (done || !v || v.readyState < 2 || !v.videoWidth) return;
      const w = Math.min(640, v.videoWidth);
      const h = Math.round(v.videoHeight * (w / v.videoWidth));
      canvas.width = w; canvas.height = h;
      ctx.drawImage(v, 0, 0, w, h);
      const found = jsQR(ctx.getImageData(0, 0, w, h).data, w, h, { inversionAttempts: 'dontInvert' });
      const meaning = found && parseQr(found.data);
      if (meaning) {
        done = true;
        result.current(meaning);
      } else if (found) {
        setError('That QR code isn’t a Shadow Talk code.');
      }
    };

    (async () => {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false });
        if (video.current) {
          video.current.srcObject = stream;
          await video.current.play().catch(() => {});
        }
        timer = setInterval(look, 250);
      } catch {
        setError('The camera didn’t open. Allow the camera for Shadow Talk in the phone’s Settings, or type the code instead.');
      }
    })();

    return () => {
      done = true;
      if (timer) clearInterval(timer);
      if (stream) stream.getTracks().forEach((t) => t.stop());
    };
  }, []);

  return (
    <div className="st-scan" role="dialog" aria-label="Scan a QR code">
      <video ref={video} playsInline muted />
      <p>Point the camera at a Shadow Talk QR code.</p>
      {error && <div className="st-error">{error}</div>}
      <button type="button" className="st-btn st-wide" onClick={onClose}>Cancel</button>
    </div>
  );
}
