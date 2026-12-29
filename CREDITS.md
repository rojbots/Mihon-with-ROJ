# Distribution notices

The Android application builds on [Mihon v0.21.3](https://github.com/mihonapp/mihon/tree/v0.21.3) and Tachiyomi. The source license is [Apache 2.0](LICENSE). Bundled components retain their own terms.

| Component | Use and terms |
| --- | --- |
| Noto Kufi Arabic | Arabic lettering, [SIL Open Font License](licenses/NotoKufiArabic-OFL.txt). |
| [Tesseract](https://github.com/tesseract-ocr/tesseract) and trained data | Local OCR, English and Arabic language assets. [Apache 2.0](LICENSE). |
| [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) and [ONNX Runtime](https://github.com/microsoft/onnxruntime) | Detection and recognition pipelines. PaddleOCR is Apache 2.0 and ONNX Runtime is MIT. |
| [Google ML Kit](https://developers.google.com/ml-kit/terms) | Android text recognition libraries, subject to their own terms. |
| [llama.cpp and ggml](https://github.com/ggml-org/llama.cpp) | Local GGUF inference in the prebuilt native runtime, [MIT](licenses/llama.cpp-MIT.txt). |
| [Helsinki-NLP OPUS-MT English to Arabic](https://huggingface.co/Helsinki-NLP/opus-mt-en-ar) | Tokenizer and model metadata, [CC BY 4.0](licenses/CC-BY-4.0.txt). ONNX conversion by onnx-community. See the [model manifest](app/src/main/assets/translation/model.json) for the revision. |
| [Boorusama](https://github.com/khoadng/Boorusama/tree/d8f73cdf9f02cd623f0f6561bde783843f42b906) | Reference for testing Gelbooru image host handling. Its Dart project is distributed separately by its authors. |
| [Apertium](https://www.apertium.org/) | Language tools for supplementary Nynorsk and Sardinian interface translations. |

Additional Android dependency licenses are available from More → About → Licenses. Optional model weights are downloaded separately. Review the terms and regional or non-commercial restrictions for the model you select in the [model catalog](app/src/main/assets/translation/catalog-v4.json). Third-party sources, online providers, extensions and their content belong to their respective owners.
