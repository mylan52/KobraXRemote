import os, uuid, json, shutil, subprocess
from pathlib import Path
from typing import Optional
from fastapi import FastAPI, UploadFile, File, Header, HTTPException
from fastapi.responses import FileResponse
from pydantic import BaseModel

ROOT=Path("/share/kobra_slicer")
JOBS=ROOT/"jobs"
CONFIG=ROOT/"config"
ORCA=Path("/opt/orca/AppRun")
TOKEN=os.environ.get("KOBRA_SLICER_TOKEN","")
MAX_UPLOAD_MB=int(os.environ.get("MAX_UPLOAD_MB","200"))
for p in (JOBS,CONFIG): p.mkdir(parents=True,exist_ok=True)
app=FastAPI(title="Kobra X Slicer API",version="0.1.0")

def auth(value: Optional[str]):
    if not TOKEN: raise HTTPException(503,"Jeton API non configuré dans l'add-on.")
    if value != "Bearer "+TOKEN: raise HTTPException(401,"Jeton invalide.")

def folder(job_id):
    if not job_id.isalnum(): raise HTTPException(400,"ID invalide")
    p=JOBS/job_id
    if not p.exists(): raise HTTPException(404,"Travail introuvable")
    return p

@app.get("/health")
def health(): return {"ok":True,"engine":"OrcaSlicer","machine_profile":"Anycubic Kobra X","profile_ready":False}

@app.post("/api/models")
async def upload_model(file: UploadFile=File(...), authorization: Optional[str]=Header(None)):
    auth(authorization)
    suffix=Path(file.filename or "").suffix.lower()
    if suffix not in (".stl",".3mf",".obj"): raise HTTPException(415,"Formats acceptés : STL, 3MF, OBJ")
    job_id=uuid.uuid4().hex[:16]; p=JOBS/job_id; p.mkdir()
    target=p/("model"+suffix); size=0
    with target.open("wb") as out:
        while chunk:=await file.read(1024*1024):
            size+=len(chunk)
            if size>MAX_UPLOAD_MB*1024*1024:
                shutil.rmtree(p,ignore_errors=True); raise HTTPException(413,"Fichier trop volumineux")
            out.write(chunk)
    (p/"job.json").write_text(json.dumps({"id":job_id,"filename":file.filename,"status":"uploaded"}))
    return {"job_id":job_id,"filename":file.filename,"size":size,"status":"uploaded"}

class SliceOptions(BaseModel):
    layer_height: float=0.20
    infill: int=15
    filament: str="Anycubic PLA"
    process: str="0.20mm Standard"
    plate: int=0

@app.post("/api/jobs/{job_id}/slice")
def slice_model(job_id:str, options:SliceOptions, authorization:Optional[str]=Header(None)):
    auth(authorization); p=folder(job_id)
    models=[x for x in p.iterdir() if x.suffix.lower() in (".stl",".3mf",".obj")]
    if not models: raise HTTPException(400,"Modèle absent")
    if not ORCA.exists(): raise HTTPException(503,"Moteur OrcaSlicer absent")
    if not 0.05<=options.layer_height<=0.40 or not 0<=options.infill<=100:
        raise HTTPException(400,"Paramètres hors limites")
    out=p/"output"; out.mkdir(exist_ok=True)
    cmd=[str(ORCA),str(models[0]),"--slice",str(options.plate),"--outputdir",str(out),"--datadir",str(CONFIG),"--export-statistics"]
    try: result=subprocess.run(cmd,capture_output=True,text=True,timeout=1800)
    except subprocess.TimeoutExpired: raise HTTPException(504,"Tranchage expiré après 30 minutes")
    log=(result.stdout+"\n"+result.stderr)[-12000:]; (p/"slice.log").write_text(log)
    if result.returncode: raise HTTPException(500,"Échec OrcaSlicer : "+log[-2000:])
    gcode=next(iter(out.glob("*.gcode")),None)
    if not gcode: raise HTTPException(500,"Aucun G-code produit : profils Orca à initialiser")
    stats={}
    stat=next(iter(out.glob("*statistics*.json")),None)
    if stat:
        try: stats=json.loads(stat.read_text())
        except Exception: pass
    meta={"id":job_id,"status":"sliced","gcode":gcode.name,"statistics":stats}
    (p/"job.json").write_text(json.dumps(meta))
    return meta

@app.get("/api/jobs/{job_id}")
def get_job(job_id:str,authorization:Optional[str]=Header(None)):
    auth(authorization); return json.loads((folder(job_id)/"job.json").read_text())

@app.get("/api/jobs/{job_id}/gcode")
def download_gcode(job_id:str,authorization:Optional[str]=Header(None)):
    auth(authorization); p=folder(job_id); meta=json.loads((p/"job.json").read_text())
    if meta.get("status")!="sliced": raise HTTPException(409,"Travail non tranché")
    f=p/"output"/meta["gcode"]
    if not f.exists(): raise HTTPException(404,"G-code absent")
    return FileResponse(f,filename=f.name,media_type="application/octet-stream")
