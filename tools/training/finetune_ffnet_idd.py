#!/usr/bin/env python3
"""Fine-tune FFNet-78S-LowRes on IDD road pixels, for a small local GPU (GTX 1650 Max-Q, 4 GB).

Same method as Finetune_FFNet_IDD.ipynb, but resumable, with a small batch plus gradient accumulation.
Written without being run: names marked CHECK may differ in your qai_hub_models version.

IDD is non-commercial research data. The resulting model is research/POC only: keep it out of git.

Usage (Ubuntu):
  python3 -m venv ~/ls-venv && . ~/ls-venv/bin/activate
  pip install torch torchvision --index-url https://download.pytorch.org/whl/cu121
  pip install qai-hub qai-hub-models opencv-python-headless numpy
  python finetune_ffnet_idd.py prepare --idd-root ~/data/idd20k      # only if level3 PNG masks are missing
  python finetune_ffnet_idd.py train   --idd-root ~/data/idd20k --own-dir ~/data/labeling
  python finetune_ffnet_idd.py export  --ckpt ~/ls-out/best.pt --idd-root ~/data/idd20k   # needs `qai-hub configure`

--own-dir is recordings/labeling from the laptop (folders images/ and labels/). Those frames are only evaluated on.
Training resumes from ~/ls-out/last.pt if it exists; stop and restart any time.
"""
import argparse
import glob
import os
import random
import subprocess
import sys

import cv2
import numpy as np
import torch
import torch.nn.functional as F

H, W = 512, 1024
ROAD_IDS = (0, 2)  # CHECK: IDD level3 ids 0 (road) and 2 (drivable fallback)


def find_root(idd_root):
    hits = glob.glob(os.path.join(idd_root, '**', 'leftImg8bit'), recursive=True)
    if not hits:
        sys.exit('No leftImg8bit folder under ' + idd_root)
    return os.path.dirname(hits[0])


def cmd_prepare(a):
    root = find_root(a.idd_root)
    n = len(glob.glob(root + '/gtFine/*/*/*_gtFine_labellevel3Ids.png'))
    print('level3 masks found:', n)
    if n:
        return
    code = os.path.join(a.workdir, 'public-code')
    if not os.path.isdir(code):
        subprocess.check_call(['git', 'clone', '-q', 'https://github.com/AutoNUE/public-code', code])
    subprocess.check_call([sys.executable, 'preperation/createLabels.py', '--datadir', root,
                           '--id-type', 'level3Id', '--num-workers', '2'], cwd=code)


class IDD(torch.utils.data.Dataset):
    def __init__(self, root, split, train):
        self.train = train
        self.items = []
        for img in sorted(glob.glob(f'{root}/leftImg8bit/{split}/*/*_leftImg8bit.*')):
            stem = img.replace('/leftImg8bit/', '/gtFine/').rsplit('_leftImg8bit', 1)[0]
            lab = stem + '_gtFine_labellevel3Ids.png'
            if os.path.exists(lab):
                self.items.append((img, lab))
        print(split, len(self.items), 'pairs')

    def __len__(self):
        return len(self.items)

    def __getitem__(self, i):
        img = cv2.cvtColor(cv2.imread(self.items[i][0]), cv2.COLOR_BGR2RGB)
        lab = cv2.imread(self.items[i][1], cv2.IMREAD_UNCHANGED)
        if lab.ndim == 3:
            lab = lab[..., 0]
        road = np.isin(lab, ROAD_IDS).astype(np.uint8)
        if self.train:
            h, w = road.shape
            s = random.uniform(0.6, 1.0)
            ch, cw = int(h * s), int(min(w, h * s * 2))
            y, x = random.randint(0, h - ch), random.randint(0, w - cw)
            img, road = img[y:y + ch, x:x + cw], road[y:y + ch, x:x + cw]
        img = cv2.resize(img, (W, H), interpolation=cv2.INTER_LINEAR)
        road = cv2.resize(road, (W // 4, H // 4), interpolation=cv2.INTER_NEAREST)
        if self.train:
            if random.random() < 0.5:
                img, road = img[:, ::-1], road[:, ::-1]
            gamma, gain = random.uniform(0.5, 1.8), random.uniform(0.5, 1.3)
            img = np.clip(255 * gain * (img / 255.0) ** gamma, 0, 255)
        x = torch.from_numpy(np.ascontiguousarray(img)).permute(2, 0, 1).float() / 255.0
        return x, torch.from_numpy(np.ascontiguousarray(road)).float()


def load_own(own_dir):
    own = []
    for lab in sorted(glob.glob(os.path.join(own_dir, '**', 'labels', '*.png'), recursive=True)):
        img = lab.replace(os.sep + 'labels' + os.sep, os.sep + 'images' + os.sep)[:-4] + '.jpg'
        if os.path.exists(img):
            x = cv2.cvtColor(cv2.imread(img), cv2.COLOR_BGR2RGB)
            x = torch.from_numpy(cv2.resize(x, (W, H))).permute(2, 0, 1).float() / 255.0
            y = cv2.resize(cv2.imread(lab, cv2.IMREAD_GRAYSCALE), (256, 128), interpolation=cv2.INTER_NEAREST) > 127
            own.append((x, torch.from_numpy(y)))
    print('own labelled frames:', len(own))
    return own


@torch.no_grad()
def iou_own(model, own, dev):
    model.eval()
    scores = []
    for x, y in own:
        with torch.autocast('cuda', dtype=torch.float16):
            logits = model(x[None].to(dev))
        pred = (logits.float().argmax(1)[0] == 0).cpu()  # app rule: class 0 = road
        inter, union = (pred & y).sum().item(), (pred | y).sum().item()
        scores.append(1.0 if union == 0 else inter / union)
    return float(np.mean(scores)), scores


def load_model():
    # CHECK: module path and how to reach the torch module vary by qai_hub_models version.
    from qai_hub_models.models.ffnet_78s_lowres import Model
    return Model.from_pretrained()


def road_logit(logits):
    return logits[:, 0] - torch.logsumexp(logits[:, 1:], dim=1)


def loss_fn(logits, y):
    z = road_logit(logits)
    bce = F.binary_cross_entropy_with_logits(z, y)
    p = torch.sigmoid(z)
    dice = 1 - (2 * (p * y).sum() + 1) / (p.sum() + y.sum() + 1)
    return bce + dice


def cmd_train(a):
    dev = torch.device('cuda')
    os.makedirs(a.out, exist_ok=True)
    root = find_root(a.idd_root)
    train_set = IDD(root, 'train', True)
    train_dl = torch.utils.data.DataLoader(train_set, batch_size=a.batch, shuffle=True,
                                           num_workers=a.workers, drop_last=True, pin_memory=True)
    own = load_own(a.own_dir)
    model = load_model().to(dev)

    steps_per_epoch = len(train_dl) // a.accum
    opt = torch.optim.AdamW(model.parameters(), lr=a.lr, weight_decay=1e-4)
    sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=a.lr, total_steps=a.epochs * steps_per_epoch)
    scaler = torch.cuda.amp.GradScaler()

    start, best = 0, None
    last = os.path.join(a.out, 'last.pt')
    if os.path.exists(last):
        ck = torch.load(last, map_location='cpu')
        model.load_state_dict(ck['model'])
        opt.load_state_dict(ck['opt'])
        sched.load_state_dict(ck['sched'])
        scaler.load_state_dict(ck['scaler'])
        start, best = ck['epoch'] + 1, ck['best']
        print('resumed after epoch', ck['epoch'], 'best', best)
    else:
        base, _ = iou_own(model, own, dev)
        best = base
        print('baseline mean IoU on our frames: %.3f (the app measured 0.826; a big gap means preprocessing differs)' % base)

    for epoch in range(start, a.epochs):
        model.train()
        opt.zero_grad(set_to_none=True)
        for step, (x, y) in enumerate(train_dl):
            x, y = x.to(dev, non_blocking=True), y.to(dev, non_blocking=True)
            with torch.autocast('cuda', dtype=torch.float16):
                logits = model(x)
            loss = loss_fn(logits.float(), y) / a.accum
            scaler.scale(loss).backward()
            if (step + 1) % a.accum == 0:
                scaler.step(opt)
                scaler.update()
                sched.step()
                opt.zero_grad(set_to_none=True)
            if step % 200 == 0:
                print(f'epoch {epoch} step {step}/{len(train_dl)} loss {loss.item() * a.accum:.3f}', flush=True)
        score, _ = iou_own(model, own, dev)
        print(f'== epoch {epoch}: IoU on our frames {score:.3f} (best so far {best:.3f})', flush=True)
        if score > best:
            best = score
            torch.save(model.state_dict(), os.path.join(a.out, 'best.pt'))
        torch.save({'model': model.state_dict(), 'opt': opt.state_dict(), 'sched': sched.state_dict(),
                    'scaler': scaler.state_dict(), 'epoch': epoch, 'best': best}, last)
    print('done. best.pt exists only if an epoch beat the baseline:', os.path.exists(os.path.join(a.out, 'best.pt')))


def cmd_export(a):
    # CHECK against current AI Hub docs: job and option names change between versions.
    import qai_hub as hub
    model = load_model()
    model.load_state_dict(torch.load(a.ckpt, map_location='cpu'))
    model.eval().cpu()
    traced = torch.jit.trace(model, torch.rand(1, 3, H, W))
    device = hub.Device(a.device)
    train_set = IDD(find_root(a.idd_root), 'train', False)
    idx = range(0, len(train_set), max(1, len(train_set) // 100))
    calib = [train_set[i][0].numpy()[None] for i in idx]
    quant = hub.submit_quantize_job(model=hub.upload_model(traced),
                                    calibration_data=hub.upload_dataset({'image': calib}),
                                    weights_dtype=hub.QuantizeDtype.INT8, activations_dtype=hub.QuantizeDtype.INT8)
    quant.wait()
    job = hub.submit_compile_job(model=quant.get_target_model(), device=device,
                                 input_specs={'image': ((1, 3, H, W), 'float32')},
                                 options='--target_runtime tflite --quantize_io')
    job.wait()
    out = os.path.join(a.out, 'ffnet_idd_w8a8.tflite')
    job.get_target_model().download(out)
    print('saved', out, '(research-only: IDD licence; do not commit)')


def main():
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest='cmd', required=True)
    for name, fn in (('prepare', cmd_prepare), ('train', cmd_train), ('export', cmd_export)):
        s = sub.add_parser(name)
        s.set_defaults(fn=fn)
        s.add_argument('--idd-root', required=True)
        s.add_argument('--out', default=os.path.expanduser('~/ls-out'))
        s.add_argument('--workdir', default=os.path.expanduser('~/ls-work'))
        if name == 'train':
            s.add_argument('--own-dir', required=True)
            s.add_argument('--batch', type=int, default=2)
            s.add_argument('--accum', type=int, default=4, help='effective batch = batch * accum')
            s.add_argument('--workers', type=int, default=2)
            s.add_argument('--epochs', type=int, default=6)
            s.add_argument('--lr', type=float, default=2e-5)
        if name == 'export':
            s.add_argument('--ckpt', required=True)
            s.add_argument('--device', default='Snapdragon 8 Gen 3 QRD')
    a = p.parse_args()
    os.makedirs(a.workdir, exist_ok=True)
    a.fn(a)


if __name__ == '__main__':
    main()
