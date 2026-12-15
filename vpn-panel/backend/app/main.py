from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

app = FastAPI(
    title="Iran VPN Panel API",
    version="0.1.0",
    description="Backend API for VPN subscription and user management.",
)

# Restrict origins before exposing the API publicly.
app.add_middleware(
    CORSMiddleware,
    allow_origins=[],
    allow_credentials=False,
    allow_methods=["GET"],
    allow_headers=["*"],
)


@app.get("/health", tags=["system"])
async def health() -> dict[str, str]:
    return {"status": "ok", "service": "iran-vpn-panel"}
