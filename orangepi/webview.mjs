const ws = new WebSocket("ws://127.0.0.1:4567/api/v1/webview");
ws.binaryType = "arraybuffer";
const timeout = setTimeout(() => {
    throw new Error("No JPEG frame from WebView");
}, 60000);
ws.onopen = () => ws.send(JSON.stringify({
    type: "loadUrl", url: "http://127.0.0.1:4567/health", width: 640, height: 480
}));
ws.onmessage = ({ data }) => {
    if (typeof data === "string") return;
    const frame = new Uint8Array(data);
    if (frame[0] !== 255 || frame[1] !== 216) throw new Error("Invalid JPEG");
    clearTimeout(timeout);
    console.log("WebView JPEG bytes", frame.length);
    ws.close();
};
