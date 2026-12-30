// Microphone and sound for the web app (Kotlin calls these from Platform.wasm.kt).
(() => {
  let stream, recorder, chunks = [], context, analyser, samples, sound, done;

  const base64 = (blob) =>
    new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(reader.result.split(",")[1] ?? "");
      reader.onerror = () => reject(reader.error);
      reader.readAsDataURL(blob);
    });

  window.assistantAudio = {
    async start() {
      stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } });
      context = new AudioContext();
      analyser = context.createAnalyser();
      analyser.fftSize = 1024;
      samples = new Float32Array(analyser.fftSize);
      context.createMediaStreamSource(stream).connect(analyser);
      const type = ["audio/webm;codecs=opus", "audio/mp4"].find((t) => MediaRecorder.isTypeSupported(t));
      recorder = new MediaRecorder(stream, type ? { mimeType: type } : undefined);
      chunks = [];
      recorder.ondataavailable = (e) => chunks.push(e.data);
      recorder.start();
    },
    level() {
      if (!analyser) return 0;
      analyser.getFloatTimeDomainData(samples);
      return Math.min(1, Math.sqrt(samples.reduce((sum, v) => sum + v * v, 0) / samples.length) * 5);
    },
    type: () => recorder?.mimeType || "audio/webm",
    async stop() {
      await new Promise((resolve) => {
        recorder.onstop = resolve;
        recorder.stop();
      });
      stream.getTracks().forEach((t) => t.stop());
      await context.close();
      analyser = undefined;
      return base64(new Blob(chunks, { type: recorder.mimeType }));
    },
    play(data) {
      window.assistantAudio.silence();
      return new Promise((resolve, reject) => {
        done = resolve;
        sound = new Audio(`data:audio/wav;base64,${data}`);
        sound.onended = resolve;
        sound.onerror = () => reject(new Error("sound"));
        sound.play().catch(reject);
      });
    },
    silence() {
      sound?.pause();
      sound = undefined;
      done?.();
      done = undefined;
    },
  };
})();
