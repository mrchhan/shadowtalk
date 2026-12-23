import React from 'react';

/** SHADOW wordmark: italic, the H in Shadow gold-orange (255,138,31), then the product name. */
export function Wordmark({ product = 'TALK', size = 26 }) {
  return (
    <div className="st-wordmark" style={{ fontSize: size }} aria-label={`Shadow ${product}`}>
      <span className="st-shadow">S<span className="st-h">H</span>ADOW</span>
      <span className="st-product">{product}</span>
    </div>
  );
}
