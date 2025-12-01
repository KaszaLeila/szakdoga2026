from fastapi import FastAPI, UploadFile, File, HTTPException
from transformers import Wav2Vec2ForSequenceClassification, Wav2Vec2FeatureExtractor
import torch
import librosa
import io
import numpy as np

app = FastAPI()

# Load model and feature extractor
MODEL_NAME = "superb/wav2vec2-base-superb-er"
print(f"Loading model: {MODEL_NAME}...")
try:
    feature_extractor = Wav2Vec2FeatureExtractor.from_pretrained(MODEL_NAME)
    model = Wav2Vec2ForSequenceClassification.from_pretrained(MODEL_NAME)
    print("Model loaded successfully.")
except Exception as e:
    print(f"Error loading model: {e}")
    # We continue so the app doesn't crash, but actual inference will fail
    feature_extractor = None
    model = None

# Emotion labels for the superb/wav2vec2-base-superb-er model
# The model usually outputs class indices which map to specific emotions.
# For this specific model, the mapping is usually:
# 0: neutral, 1: happy, 2: angry, 3: sad, etc. 
# We will verify this mapping or use the model's config.
if model:
    id2label = model.config.id2label
else:
    id2label = {}

@app.get("/")
async def root():
    return {"message": "Speech Emotion Recognition API is running"}

@app.post("/analyze")
async def analyze_audio(file: UploadFile = File(...)):
    if not model or not feature_extractor:
        raise HTTPException(status_code=500, detail="Model not loaded")

    try:
        # Read audio file
        contents = await file.read()
        
        # Load audio using librosa (needs to be 16kHz for Wav2Vec2)
        # Librosa expects a path or file-like object. 
        # We use io.BytesIO to wrap the bytes.
        audio, sr = librosa.load(io.BytesIO(contents), sr=16000)

        # Process audio
        inputs = feature_extractor(audio, sampling_rate=16000, return_tensors="pt", padding=True)

        # Inference
        with torch.no_grad():
            logits = model(**inputs).logits

        # Get predicted class
        predicted_ids = torch.argmax(logits, dim=-1)
        predicted_id = predicted_ids.item()
        # Try to get label, handling int/str key mismatch
        predicted_label = id2label.get(predicted_id) or id2label.get(str(predicted_id))
        
        if predicted_label is None:
             predicted_label = f"Class {predicted_id}"

        return {
            "emotion": predicted_label,
            "confidence": float(torch.softmax(logits, dim=-1).max())
        }

    except Exception as e:
        import traceback
        traceback.print_exc()
        print(f"Error processing audio: {e}")
        raise HTTPException(status_code=500, detail=f"Server Error: {str(e)}")

if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="0.0.0.0", port=8000)
