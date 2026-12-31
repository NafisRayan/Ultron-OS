import { useEffect } from 'react';

/** Ultron's "open chat" now leads to the main interface's chat. */
export function OpenChat() {
  useEffect(() => {
    (window.top ?? window).location.assign('/#/chat');
  }, []);
  return null;
}
