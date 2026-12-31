"""Shipping check: export wav2vec2-base-960h to ONNX, compare ONNX Runtime fp32 / int8 against PyTorch.

Answers whether the Rust port (ort crate) can run the model, and what int8 buys on CPU.
"""

import argparse
import json
import sys
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort
import torch
import torchaudio
from onnxruntime.quantization import QuantType, quantize_dynamic

from align import SR, load_audio


def run_chunks(fn, wav, chunk_s=30):
    out, t0 = [], time.perf_counter()
    for s in range(0, len(wav), chunk_s * SR):
        seg = wav[s: s + chunk_s * SR]
        if len(seg) >= 800:
            out.append(fn(seg))
    return np.concatenate(out), time.perf_counter() - t0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--audio", required=True)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--dir", required=True)
    a = ap.parse_args()
    d = Path(a.dir)
    d.mkdir(exist_ok=True)
    torch.set_num_threads(a.threads)
    model = torchaudio.pipelines.WAV2VEC2_ASR_BASE_960H.get_model().eval()
    fp32, int8 = d / "w2v_base.onnx", d / "w2v_base.int8.onnx"
    if not fp32.exists():
        torch.onnx.export(model, torch.zeros(1, SR * 30), fp32, input_names=["wav"], output_names=["logits"],
                          dynamic_axes={"wav": {1: "samples"}, "logits": {1: "frames"}}, opset_version=17)
    if not int8.exists():
        quantize_dynamic(str(fp32), str(int8), weight_type=QuantType.QInt8)
    wav = load_audio(a.audio)

    with torch.inference_mode():
        ref, t_torch = run_chunks(lambda s: model(s[None])[0][0].numpy(), wav)
    res = {"audio_s": len(wav) / SR, "torch_fp32": {"wall_s": t_torch}}
    for name, path in [("onnx_fp32", fp32), ("onnx_int8", int8)]:
        so = ort.SessionOptions()
        so.intra_op_num_threads = a.threads
        sess = ort.InferenceSession(str(path), so, providers=["CPUExecutionProvider"])
        em, t = run_chunks(lambda s: sess.run(None, {"wav": s[None].numpy()})[0][0], wav)
        agree = float((em.argmax(-1) == ref.argmax(-1)).mean())
        res[name] = {"wall_s": t, "argmax_agreement": agree, "max_abs_diff": float(np.abs(em - ref).max()),
                     "file_mb": path.stat().st_size / 1e6}
    for k in ("torch_fp32", "onnx_fp32", "onnx_int8"):
        res[k]["x_realtime"] = res["audio_s"] / res[k]["wall_s"]
    print(json.dumps(res, indent=1))


if __name__ == "__main__":
    main()
