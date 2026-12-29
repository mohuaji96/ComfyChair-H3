# ComfyChair H3

English | [简体中文](README.md)

A native Android client for ComfyUI. Generate images and video, compose prompts, and manage assets on your phone; the server is still your own ComfyUI.

Android 13+ · GPL-3.0 · bring your own ComfyUI server

> Built on [ComfyChair](https://github.com/legal-hkr/comfychair) and released under GPL-3.0. Not affiliated with the ComfyUI team.

---

## At a glance

- **Images**: text to image and image to image on two tabs; editing and inpainting with a brush and feather control; up to 5 LoRAs per chain, strength -100 to 100
- **Video**: text to video, image to video, video to video on three tabs; separate high-noise and low-noise chains; source video up to 100 MB
- **H3 workspace**: 4 bundled templates, 4 modes that switch with the material you drop in; first frame, last frame, up to 9 references and 3 audio tracks; relay takes (needs the companion plugin), auto-written last-frame declaration, second-pass refinement, presets, resumable jobs
- **Burst projects**: one chain split into segments that continue each other; public assets are shared across the chain and detach as soon as you edit a cell; the previous tail frame takes over, or upload the previous video and its last frame is used; every segment is submitted as a full graph, so models and sampler values really apply; needs the ComfyUI plugin
- **Prompt tools**: 2625 words across 39 categories, split into SFW and NSFW libraries (SFW is 1518 words across 41 categories); four-act story composer with 4 cast sizes; optional rewrite by an external model
- **Visible progress**: a status lamp that shows connection and model inventory at a glance, a progress bar that reports the stage and elapsed time, and a sampling preview that plays as an animation — stop the moment it looks wrong
- **Keeps and hides**: the gallery cache survives a ComfyUI restart (5 GB default cap), any result can be hidden with one tap, and memory-only mode leaves nothing on disk

---

## Screenshots

### Image generation and result control

<p align="center">
  <img src="screenshots/01-image-generating.jpg" width="250" />
  <img src="screenshots/03-image-size.jpg" width="250" />
  <img src="screenshots/02-image-hidden.jpg" width="250" />
</p>

The hide control sits in the top-right corner while an image renders. The size panel applies a ratio in one tap and still accepts exact dimensions. One tap on the eye pulls the result off the screen and leaves "Result hidden / Tap to restore".

### H3 workspace

<p align="center">
  <img src="screenshots/04-h3-frames.jpg" width="250" />
  <img src="screenshots/05-h3-reference.jpg" width="250" />
</p>

Left: the first/last-frame window. With both slots empty it is a text-to-video run, and the bar underneath reads "15 s = 362 frames @ 24 fps" as you change the duration.
Right: reference-to-video. Two references numbered P1 and P2, a last frame attached, the auto-written declaration turned on, relay takes and audio references all on one screen.

### Sampling preview

<p align="center">
  <img src="screenshots/10-sampling-step1.jpg" width="250" />
  <img src="screenshots/11-sampling-step3.jpg" width="250" />
</p>

Step 1 and step 3 of the same run. The frame resolves out of noise while the title reports the step, the time per step and the elapsed time. Cancel at any point.

### Tags and gallery

<p align="center">
  <img src="screenshots/06-tags-sfw.jpg" width="200" />
  <img src="screenshots/07-story-sfw.jpg" width="200" />
  <img src="screenshots/09-tags-nsfw.jpg" width="200" />
  <img src="screenshots/08-gallery.jpg" width="200" />
</p>

Left to right: (1) the tag composer on the SFW library (41 entries, 1518 words), (2) the story composer's four-act template, (3) the NSFW library with its reinforcement switches, (4) the gallery filtered by type.

### Burst workspace

<p align="center">
  <img src="screenshots/15-burst-workspace.jpg" width="180" />
  <img src="screenshots/12-burst-project.jpg" width="180" />
  <img src="screenshots/13-burst-segment.jpg" width="180" />
  <img src="screenshots/14-burst-defaults.jpg" width="180" />
</p>

Break one long clip into several segments: create a project, set the parameters the whole chain shares once, then fill in each segment and submit the chain in one go.

- **A project is a clip**: its own asset library, segments, reference slots and default parameters; drafts save themselves so you can stop and come back
- **Shared assets across the chain**: nine at most, order is the number; replace one file and every segment using it follows; edit a single segment and it detaches
- **A segment holds only what differs**: prompt, duration (1–15 s), handover, its own references and its own LoRA
- **Two ways to continue**: take the previous tail frame, or upload the previous video and its last frame is extracted
- **Full-graph submission**: each segment is rendered into a complete workflow graph, so models, LoRA and sampler values really apply instead of only numbers being sent
- **Task management**: progress and results live in Burst tasks, where a chain can be paused, resumed or stopped
- **Drafts first**: unsubmitted drafts sit above submitted tasks, so a new project needs no scrolling; submitted tasks fold away, tap the header row to open or close them

> **Needs the ComfyUI plugin.** Burst is not a phone-only feature: your ComfyUI must run [ComfyUI H3 Relay](https://github.com/mohuaji96/ComfyUI-H3Relay) 1.1.0 or newer. Without it, or with an older version, the burst entry in the app refuses to open and says why. See [Companion plugin](#companion-plugin-relay-needs-it).

---

## H3 video workspace

A dedicated tab for MiniMax H3 work, from the first idea to a finished clip.

**Modes follow the material.** A first frame alone means image to video. Add a last frame and it becomes first-and-last-frame video. Text only is text to video. Drop in references and it is reference-to-video. You never pick a mode first and then fill it; the workflow is detected from its nodes, so your own H3 workflow works the same way.

**Material slots.** First frame, last frame, up to 9 references and up to 3 independent audio tracks. A reference can be disabled without being deleted, which makes it easy to try several compositions in turn. Audio can be reordered, replaced or removed track by track. Everything is numbered in submission order, matching the image references in the prompt.

**Burst chains.** Split a long clip into segments that continue each other, up to 48. A segment can take the previous tail frame, or you upload the previous video and its last frame is extracted as the handover reference. The whole chain is submitted at once and ComfyUI runs it segment by segment, so a locked screen or a closed app changes nothing. Progress lives in the queue drawer, where you can pause, resume or stop. **Needs the companion ComfyUI plugin**, see [below](#companion-plugin-relay-needs-it).

**Auto-written last-frame declaration.** When you continue from a previous clip, the model has to know that the first image is the last frame of the previous segment, or it redraws the scene from scratch. The app can insert that sentence at the top of the prompt, checks for an existing one first (so it will not write a duplicate if you already did it by hand), and can take it back with one tap. If the prompt already declares a different picture number, it refuses to write and tells you to fix the prompt first.

**Second-pass refinement.** After the clip is done, run it through an upscale model once more, with its own target megapixels, step count and upscale model. The main sampling settings are untouched.

**Upscaling and frame interpolation.** A super-resolution multiplier and interpolation smoothing for resolution and motion. The multiplier's name alone does not explain it, so a question mark sits beside the label and opens a short note on which pass it upscales, how to pick the factor, and the RTX requirement.

**Parameter presets.** Save a full set of settings under a name and apply it next time in one tap, or save the current settings as a new version of the workflow while leaving the original alone.

**Pre-flight checks.** Missing first frame, too many references, out-of-range megapixels, dimensions that are not valid integers — all listed before submission instead of waiting for ComfyUI to reject the job.

**Resumable jobs.** The job id is written locally at submission. If the app is recycled, sent to the background or the phone is locked, reopening it reattaches to the running job instead of losing a clip that took a minute to render.

## Workflows: four built in, matching JSON included

Four phone-oriented H3 templates ship with the app, so it runs the moment you install it. The first two sample once. The last two are **two-pass**: a low-resolution pass first, then an upscale and a second refinement pass, which holds detail better at the same step count at the cost of one extra sampling run.

| Bundled template | Modes | Sampling |
|---|---|---|
| `ttv_h3_mobile_frames` | Text / image / first-and-last frame in one template | Single pass |
| `itv_h3_mobile_r2v` | Reference to video (several references + three audio tracks) | Single pass |
| `itv_h3_mobile_guide_turbo` | Text / image / first-and-last frame | Two-pass + Turbo |
| `itv_h3_mobile_r2v_turbo` | Reference to video | Two-pass + Turbo |

**The same four JSON files are in this repository**, so you can open them on a desktop first and see which node or model you are missing:

| File | Notes |
|---|---|
| [`workflows/ttv_h3_mobile_frames.json`](workflows/ttv_h3_mobile_frames.json) | Drag straight into ComfyUI |
| [`workflows/itv_h3_mobile_r2v.json`](workflows/itv_h3_mobile_r2v.json) | Drag straight into ComfyUI |
| [`workflows/itv_h3_mobile_guide_turbo.json`](workflows/itv_h3_mobile_guide_turbo.json) | Drag straight into ComfyUI; contains subgraphs |
| [`workflows/itv_h3_mobile_r2v_turbo.json`](workflows/itv_h3_mobile_r2v_turbo.json) | Drag straight into ComfyUI; contains subgraphs |

The two two-pass templates are built on **LokkenJP**'s TenEros two-pass examples (`H3_Turbo_2Pass_ErosMax_b7_simple_v7` and `advanced_refmods_v9` from [SampleWorkFlowTwoPassOptimized](https://huggingface.co/LokkenJP/TenEros_Max_optimized_learned/tree/main/SampleWorkFlowTwoPassOptimized)): two `BasicScheduler` + `SamplerCustomAdvanced` pairs, the first producing a low-resolution result, `MiniMaxH3LatentUpscaleWithModel` scaling it up before the second pass, `MiniMaxH3SigmaShift` aligning the noise schedule, and `LokkenVideoPostProcessing` at the end. The templates were redrawn for phones and the two passes sit inside a subgraph, so nodes and links do not map one-to-one onto the examples — reselect the models for your own ComfyUI before use.

The UNET and LoRA names inside the bundled templates are the filenames from the machine they were built on, so they will not match yours. Two ways forward:

- Keep the bundled template and reselect the files on your ComfyUI under "Models and LoRA";
- Or drag the JSON from `workflows/` into ComfyUI, where a missing node fails loudly and a missing model is visible in the loader.

All four are in **ComfyUI UI format** (`nodes` / `links`), so they open when dropped into the web app. The app stores the same graphs in **API format**, which is what gets submitted. The two two-pass templates keep both passes inside a subgraph and need a ComfyUI build with subgraph support — all four open without errors on 0.46.1.

To import a workflow someone shared: Workflow management → Import JSON → pick the file. Bundled or imported, **reselect UNET / CLIP / VAE / LoRA from your own ComfyUI**, otherwise the job fails with a missing-model error.

### Required custom nodes

These templates use the following node packs. Missing any one of them produces an unknown-node error on import or submission.

| Node pack | Nodes used |
|---|---|
| MiniMax H3 nodes | `MiniMaxH3ImageToVideo`, `MiniMaxH3ReferenceToVideo`, `MiniMaxChunkFeedForward`, `MiniMaxLowVRAMAttention`, `MiniMaxH3MemoryEfficientSageAttentionPatch` |
| ComfyUI-KJNodes | `ModelPreviewOverrideKJ`, `PathchSageAttentionKJ` |
| rgthree | `Power Lora Loader`, `Display Any` |
| ComfyUI-Easy-Use | `easy seed`, `easy cleanGpuUsed`, `easy clearCacheAll` |
| VideoHelperSuite | `VHS_VideoCombine`, `VHS_LoadAudioUpload` |
| Other | `ComfyMathExpression`, `ResolutionSelector`, `CR Text`, `VRAM_Debug`, `ApplyMiniMaxH3FirstBlockCache` |
| Two-pass templates only | `MiniMaxH3LatentUpscaleWithModel`, `LatentUpscaleModelLoader`, `MiniMaxH3SigmaShift`, `LokkenVideoPostProcessing`, `RTXVideoSuperResolution` |

### About the speed-up nodes

The sample workflows ship with a stack of accelerators so they fit on modest hardware. **None of them is required**, and removing them does not change correctness:

- **4-step LoRA** (`...turbo_4step_v1.2_768p...`): `LoraLoaderModelOnly` at strength 1.0, pushing sampling down to 4 steps. Swap it or drop it and raise the steps back to around 20
- **SageAttention patches** (`PathchSageAttentionKJ` + `MiniMaxH3MemoryEfficientSageAttentionPatch`): saves memory and time, needs SageAttention installed; delete both nodes if you do not have it
- **First-block cache** (`ApplyMiniMaxH3FirstBlockCache`): only in the first-and-last-frame template, reuses attention blocks across steps
- **Easy-Use cleanup** (`easy cleanGpuUsed`, `easy clearCacheAll`): releases VRAM after each run
- **Low-VRAM attention** (`MiniMaxLowVRAMAttention`): skip it when you have enough memory

## Prompt engine

**Tag composer**: a library of 2625 words across 39 categories (SFW is 1518 words across 41), drawn per slot and joined into a single prompt.

- Separate single and multi-person structures; the cast size follows your choice
- Reroll one category by name, or the whole section
- Lock a slot so it stays out of rerolls
- Conflicting words grey out automatically, so "bare lower body" never lands beside "long dress"
- Skip an individual slot for this round
- Tap a word to complete it, with recently used words close at hand
- Three quality settings: enhanced (stronger conflict handling plus light prompt cleanup), standard (base conflict handling), and recent-word avoidance
- An NSFW library switch; turn it off and only SFW words are drawn, never mixed
- Positive and negative prompts kept apart, each copyable on its own
- Import (merge or replace), export, or restore the bundled library

**Story composer**: 4 cast sizes (solo, one man and one woman, one man and two women, two women) and four-act narrative templates that arrange people, setting, action and dialogue into a complete scene. Reroll any section, turn dialogue off, and use the separate second-woman field group in multi-person casts. The full story can be viewed and copied.

**Prompt optimization**: connect an external model to rewrite a prompt. Supply the endpoint, model name and key yourself, send a composer result over in one tap, and keep a history so you can compare before and after.

## Image generation

- **Text to image**: prompt straight to image, positive and negative edited separately, with a generate button inside the full-screen editor
- **Image to image**: editing mode for style transfer with up to 2 references; inpainting with a mask, adjustable brush size and edge feather
- **Source and result**: swap the small previews; the source has its own toolbar for replace, remove and mask
- **Parameters**: seed, steps, size and scale in the bottom row, opening into a full options panel; the plus and minus buttons step along the values the node allows
- **Size**: seven preset ratios applied in one tap, or exact width and height; ratio and megapixels are alternatives
- **LoRA**: up to 5 per chain, strength -100 to 100, coarse stepping plus a fine slider; checkpoint and UNET workflows each keep their own chain
- **Results**: page through a batch with a thumbnail strip; one menu saves, shares, shows the generation parameters, or sends the image to another screen

## Video generation

- **Text to video**: prompt only, with high-noise and low-noise models and LoRAs chosen separately
- **Image to video**: bring a still to life, with adjustable duration and frame rate
- **Video to video**: restyle, restore or upscale; the source comes from the phone or an existing result, up to 100 MB; it plays in the preview area and swaps with the result
- **Length and frames**: aligned to the frame grid declared by the workflow's nodes (4n+1 for Wan, 17n+5 for H3), with duration, frame rate and frame count kept in step and no cap imposed by the app
- **Playback**: sound, scrubbing that moves the picture with it, frame stepping, and a loop switch that is remembered

## Run status

**Status lamp**: one small lamp in the same corner on every screen.

- Green: ComfyUI is reachable, the model inventory and node parameters are loaded
- Amber with "Connecting": the phone is reaching ComfyUI
- Amber with "Reading": connected, counting models, LoRAs and VAEs
- Red with "Offline": cannot reach ComfyUI
- Red with "Read failed": connected, but the parameters cannot be read

Tap it to open a card with the address, the connection state, whether node parameters are ready, and how many models, LoRAs, text encoders and VAEs ComfyUI reports.

**Progress bar**: a thin line under the title, stage on the left, elapsed time on the right.

Stages advance in real order: preparing → loading models → sampling → decoding → muxing video → writing the file. Only sampling reports a real step count (step 3 of 20); the other stages have nothing countable, so the bar animates instead of inventing a percentage. If the connection drops for more than a second and a half, the right side reads "12 min elapsed · Reconnecting", which tells you the number stopped moving because the phone is reconnecting, not because the job died.

**Sampling preview**: the picture appears while it is being made, resolving from noise into a figure and then a face.

- Labelled "Sampling preview · step 8 of 20"
- Shows the time per step, so you can estimate what is left
- Expandable, and collapsible to a single line ("Sampling preview off · Tap to restore")
- **Cancel the current run** right there
- Intermediate frames play as an animation, so motion and posture can be judged before the clip finishes

## Privacy and storage

**Hiding results**: the eye icon in the top-right corner of the image and video previews pulls the finished piece off the screen and leaves "Result hidden / Tap to restore". No files are deleted, the gallery is untouched and the queue keeps running. Each workspace remembers its own state across restarts, and the next submission opens the preview again automatically.

**Memory only**: generated media is not written to disk by default and is cleared on exit; saving on exit or writing to the device are opt-in. In memory-only mode the system task switcher shows no preview.

**Cache and favourites**: thumbnails and full-size images are cached separately, evicted least-recently-used past the cap (5 GB default, adjustable). Favourites are never evicted, and clearing removes only what is not favourited, reporting how much space that frees.

**Still usable after a ComfyUI restart**: ComfyUI keeps its history in memory, so a restart empties it — but the phone's cache is still there.

- Entries with a local copy become "local only" and stay in the gallery
- Picking from "Past results" reads the original from the gallery cache and re-uploads it as a ComfyUI input asset
- Re-uploaded assets live in their own subfolder of ComfyUI's input directory, so a deleted original or a cleared history no longer matters

As long as the cache is there, those assets can still be selected, used and submitted. If the cache was evicted and ComfyUI has also cleared the file, selecting the entry says so instead of failing silently.

## Queue and recovery

**Queue**: the counter in the top bar keeps your jobs and other clients' jobs apart. The queue panel cancels, pins and removes your jobs, shows other clients' jobs with their progress and position without letting you change them, and can clear everything. The same queue serves both ordinary generations and H3 relay takes.

**Resumable jobs**: the job id is written locally at submission, so a job survives the app being recycled, backgrounded or the phone locked.

## Gallery

- Adaptive grid, collapsing top bar, pull to refresh, duration shown on video
- Filter by type: all, images, video, extracted frames, favourites, relay takes
- Long-press to select, then save, share or delete in bulk; other results from the same job are flagged, because ComfyUI deletes by whole job
- Open an item for its generation parameters: prompt, model, seed, steps
- Deletion can be undone for a few seconds before it reaches ComfyUI
- Extracted frames are grouped separately and can be saved, shared or used as material

## ComfyUI and connection

- **Multiple ComfyUI instances**: each with its own settings and optional automatic sign-in
- **Protocol**: HTTPS and HTTP both work, HTTPS preferred; a ComfyUI that has been used over HTTPS never drops to plain HTTP without confirmation
- **Certificates**: system-trusted certificates pass straight through; a self-signed or private CA asks you to confirm its SHA-256 fingerprint once, and only that certificate is accepted afterwards
- **Authentication**: HTTP basic auth, API key or bearer token, and browser single sign-on behind a reverse proxy
- **Offline mode**: offered automatically when ComfyUI cannot be reached, letting you browse what is already on the phone
- **ComfyUI check-up**: ComfyUI, OS, Python and PyTorch versions, RAM and VRAM use, and one-tap free memory, unload models and clear ComfyUI history

## Workflow editor

- **Four modes**: node graph (read-only), node values, structural editing, field mapping
- **Node graph**: ComfyUI colours adapted to light and dark themes, Bézier or Hermite links; below 40% zoom nodes become title blocks that expand on tap; the selected node's links are emphasised and the rest recede
- **Node values**: every editable input on a node, changes marked individually, revert one or all
- **Node management**: browser by category tree or by name; add, remove, duplicate, bypass, rename and clean up orphaned nodes; socket menus connect, insert a compatible node, or disconnect
- **Groups and notes**: frosted group backgrounds, Markdown in notes
- **Subgraphs**: define once, use in several places; create from a selection, unpack, add or remove sockets, manage exposed values
- **Field mapping**: assign each field's source on import, with one field able to draw on several nodes or none
- **Custom fields**: promote any node value — including inside a subgraph — to its own field, with a control matching its type, validation before generation and per-workflow memory
- **Three formats**: ComfyUI UI format, ComfyUI API format and ComfyChair's own, all importable and exportable
- **Workflow list**: filter and enable or disable, with each workflow remembering its own parameters

## Settings and updates

- **ComfyUI**: connection, certificates, model list refresh
- **Generation**: default parameters, media and privacy, language, workflow editor
- **Data**: backup and restore (connections, workflows, custom settings, never passwords or tokens), cache clearing, debug log, reset to a fresh state while keeping ComfyUI connections
- **Updates**: an in-app check against the published release, comparing version codes rather than version strings, once a day; release notes ship in the package in both Chinese and English and follow the system language

## Getting started

**1. Install.** Download the APK from the releases page. The package name differs from the upstream app, so both can be installed side by side.

**2. Connect.** Enter the ComfyUI address and port (for example `http://192.168.1.10:8188`). A ComfyUI with a password or token ask for it here; behind a reverse proxy that needs a login, choose browser sign-in. A self-signed certificate asks you to confirm its SHA-256 fingerprint once.

**3. Wait for a green lamp.** When the lamp turns green the model list and node parameters are loaded and generation can start. If it is red, open the card first instead of tapping generate.

**4. Pick a workflow.** The H3 tab uses a bundled template by default, but its UNET and LoRA names come from the machine it was built on, so reselect them under "Models and LoRA". Other workflows can be imported from Workflow management.

**5. Make the first clip.** Write the prompt, then place material according to the mode: a first frame alone gives image to video, adding a last frame gives first-and-last-frame video, and nothing at all gives text to video. Once submitted, the progress bar reports the stage and the sampling preview shows the picture forming.

**6. Find the result.** It is in the gallery and in the preview area; the eye icon pulls it off the screen. Favourite anything you want to keep, since favourites are never evicted from the cache.

## Requirements

- Android 13 (API 33) or newer
- A reachable ComfyUI
- A network path between the phone and ComfyUI (LAN, tunnel or reverse proxy all work)
- Relay additionally needs the companion [ComfyUI H3 Relay](https://github.com/mohuaji96/ComfyUI-H3Relay) plugin, 1.1.0 or newer, on your ComfyUI; nothing else does

## Building

```bash
./gradlew :app:assembleRelease
```

Release builds need a signing configuration. Debug builds install directly, but they share the release package name, so the two cannot coexist.

## Companion plugin: relay needs it

**Relay is a two-sided feature.** The phone plans the segments, composes the prompts and packs each segment's complete workflow; the [ComfyUI H3 Relay](https://github.com/mohuaji96/ComfyUI-H3Relay) plugin on your ComfyUI takes the whole chain, runs every segment inside ComfyUI in order, and hangs each last frame on the front of the next segment.

| Side | Does | Does not |
| --- | --- | --- |
| ComfyChair H3 (this app) | Plan the segments, compose the prompts, write the last-frame declaration, hand the whole chain over once, watch progress | Touch your workflow, clean up files on your ComfyUI |
| ComfyUI H3 Relay (plugin) | Run each segment on ComfyUI in order, take the last frame, chain the next one | Delete files, rewrite prompts, take over your queue |

With the plugin installed, the relay switch in the H3 workspace becomes usable. Flipping it first asks ComfyUI whether a plugin is there and new enough; if not, the switch flips straight back with a reason, so you are never left with something that looks like it is running and is not.

- **Repository**: [mohuaji96/ComfyUI-H3Relay](https://github.com/mohuaji96/ComfyUI-H3Relay) (public, with the full endpoint list)
- **Version pairing**: plugin 1.1.0 or newer with app 0.9.8.8382.636-h3 (versionCode 503) or newer; turning relay on checks the plugin version and refuses with an upgrade hint if it is too old
- **Install**: drop the folder into ComfyUI's `custom_nodes` and restart ComfyUI; the ComfyUI console prints whether the plugin mounted
- **The plugin alone is not enough**: it has no UI of its own and only accepts work from this app, so installing it starts nothing by itself

**Each segment runs with your own model and settings.** What the phone sends is a complete workflow per segment, not a handful of numbers, so the plugin never overwrites your UNet and LoRA with the ones in its bundled template — model, LoRA weights, resolution, steps, sampler and scheduler all stay exactly as you planned them. From the second segment on, the last-frame slot holds a placeholder that the plugin swaps for the real tail frame it just produced; if it cannot find the placeholder it errors out rather than quietly falling back to the sample image in the template.

**Hand it over and forget the phone.** The whole chain goes to ComfyUI in one request and ComfyUI does the running; the phone only asks for progress every two seconds. A locked screen, a backgrounded app or a closed app changes nothing, and reopening picks the progress back up. To stop, use Stop in the queue drawer — the segment that is running is allowed to finish and is kept, so no compute goes to waste.

## Companion tool

**Browser composer**: the same tag and story engine as a local web page, for composing prompts on a large screen and copying them out. All four libraries (main, SFW main, story, SFW story) match the app exactly and are compared file by file by a checking script — an unsynced change on either side fails the check.

## Known limits

- Hiding results is wired into the five image and video generation screens; the H3 workspace does not have it yet
- The local cache defaults to 5 GB and is adjustable in settings; past it, entries are evicted least-recently-used except favourites
- Assets copied to ComfyUI cannot be cleaned up by the client, since ComfyUI exposes no delete endpoint; a dedicated subfolder and hash-based filenames keep the growth bounded
- A single reference is capped at 32 MB, an audio track at 64 MB, and a source video at 100 MB
- The tag and story libraries are bundled resources: raise the library version whenever you change them, or an upgrade keeps reading the copy already on the phone

## Project info

| | |
| :--- | :--- |
| Version | 0.10.2-h3 (version code 566) |
| Platform | Android 13 (API 33) and newer |
| Package | `com.comfychair.h3` |
| Base | [ComfyChair](https://github.com/legal-hkr/comfychair) (GPL-3.0) |
| Bundled workflows | 6 H3 templates: text, image, first-and-last frame, reference to video, two two-pass Turbo and two ErosMax two-pass |
| Tag library | 39 categories, 2724 words; SFW 41 categories, 1518 words |
| Story library | 4 cast sizes, 4 four-act templates; 1404 NSFW words, 1542 SFW words |
| Content rating | SFW and NSFW libraries side by side; the NSFW switch controls which one is drawn, and turning it off keeps everything SFW |

## Changelog

Recent releases:

- **0.10.2 (vc 566)**: After a burst task is stopped on the computer, the phone card no longer stays at the progress shown before the stop and Pause or Stop no longer comes back as "The server refused that request" with no reason (the stop note stored in the task was being read as a refusal); burst tasks that ended on a failed segment can be read back on the phone again.
- **0.10.1 (vc 565)**: Fixed the background progress notification counting stale H3 submissions as running tasks (one job showed as three), clearing H3 records from another server or gone from the server queue and history, and dropping the record right away when an H3 job is stopped or your queue is cleared; also fixes the "Connection lost" dialog flashing every two seconds after the link recovers.
- **0.10.0 (vc 563)**: Background resilience and LoRA weight input fixes: stale-socket probing and gentle retries on foreground resume, remembering known HTTP endpoints on reconnect, automatic reconnect on network recovery/switch, resilient background watch with progressive backoff across image/video/H3/burst (enabled by default) plus background completion notifications; fixed LoRA weight inputs in H3 workflow slots and Burst editors refusing to clear and snapping back to 0.0; plus five fixes from the app/relay audit (finished H3 jobs leave the pending ledger, Burst drafts share one lock across screens, deleting a draft keeps assets a live task still needs, suffixed dev relay builds are not read as older, reconnects drop stale sockets at once).
- **0.9.8.8382.682 (vc 561)**: Full-app audit fix batch, plus a navigation fix so the Image tab can be reached again after opening Settings and a secondary settings page from another tab (and tapping the page's own tab in Settings no longer reloads it): scrollable size picker, recalculating the partner side after snapping at large steps, clearing boundary warning on swap; prompt counts are per character (Chinese characters, letters and digits count 1; spaces, punctuation and line breaks do not) and no dangling arrow in zero-word optimization history; gallery local-only undo deletion actually deletes local files, Memory-only mode keeps original images off disk while retaining metadata, viewer guards against stale video loads, cache-clear count never goes negative, rebuilt cache entries show missing placeholders; burst audio deletion checks cross-project references, batch apply preserves inherited public images, autosave reads and writes under one lock, segment renumber keeps custom names and keys per-segment UI state, asset deletion clears manual tail-frame references, tail-frame extraction preserves concurrent edits, downsampled thumbnails and unreferenced asset cleanup; H3 Studio reloads drafts per server; Story and Tag Composers isolate profile switches, apply new defaults immediately, preserve locked sections on reroll and filter excluded tags; shared-server job claim tightened, queue state updates synchronized, WebSocket handshake failures recover cleanly, re-login resets reconnect count, status polling throttled, last-failure details populated, empty numeric fields rejected and restored custom fields validated.
- **0.9.8.8382.681 (vc 560)**: The size picker is reworked: Keep width and Keep height are renamed Fixed width and Fixed height; with the ratio locked only the fixed side can be edited, and the other side is greyed with a lock and fills itself in; it follows the picked ratio or the width-to-height ratio captured when locking, so typing a size digit by digit no longer runs the other side away; both sides align to the selected step; the picker now offers twelve ratios, adding 4:5, 5:4, 1:2 and 2:1 in a third row; each workflow remembers its lock, fixed side and step; Reset restores the workflow defaults, opening the picker no longer changes the numbers, common sizes follow the current step, empty or out-of-range sides are flagged, invalid numbers are not saved when switching workflows, and hitting a limit no longer highlights another ratio; the full options panel and the quick size control share one editor. Prompt fields now show a live word count — on image and video pages, burst segments and in positive and negative full-screen editors — counting each Chinese character, English word and run of digits as one and ignoring punctuation and spaces; saved prompts, templates and optimization history use the same count.
- **0.9.8.8382.680 (vc 559)**: The app package is much smaller, with features and data unchanged. Added: built-in Qwen Image 2.1, Qwen Image 2.1 Turbo and MOSS Image, with their edit versions and background removal; up to 15 reference images per edit workflow (9 for MOSS Image Edit); prompt templates with a {prompt} placeholder to wrap your words; pinch the Gallery between two and five columns (remembered, restored from backups), the grid follows the item shown in the viewer, and a zoomed image dragged past its edge switches to the previous or next one; the last back on the main screen sends the app to the background. Fixes: camera photos used as a source or reference image are turned upright by their capture orientation; inverting the inpainting mask keeps the whole area inverted; items in the lower part of long menus (models, LoRAs, workflows) can be tapped normally; refreshing the model list waits longer so servers with many nodes or models no longer fail as easily, and a late answer from a previous server can no longer replace the current list after switching; queue jobs whose workflow has no prompt show the workflow name; a reconnect left pending in the background is cleared on return and a connection lost during generation is reported once; bottom buttons on the login screen and welcome wizard and the add button on the workflow list are no longer covered by snackbars, and the workflow deleted or duplicated message no longer vanishes at once; Gallery records and cached images survive a server restart that clears its history, clearing the cache deletes only the images while records and favorites stay, pull-to-refresh no longer removes cached images, and leaving Settings through a bottom tab no longer sends Back to the Settings page.
- **0.9.8.8382.679 (vc 558)**: Back is reworked: switching tabs or sources no longer adds history, Back from any tab returns to the page the app opened on, and a second Back leaves the main screen for the home screen instead of showing the login screen; switching away and back keeps the scroll position, gallery filter and open burst folder. Switching gallery categories also steps back: selection closes first, then the burst folder, then the previous category with its folder restored. Story composer Back returns to the prompt composer; leaving the burst editor always saves first and stays open with Retry on failure; Back while the viewer is closing no longer closes the screen underneath; clearing a prompt can be undone for two minutes; the back arrow on the import-from-server page cancels a download first. Also includes queue ownership, backup restore provider bindings, burst copy assets, tail-frame slot validation, server-scoped job recovery and per-server drafts fixes.
- **0.9.8.8382.678 (vc 557)**: the Tag Composer gains an Outfits entry that swaps the whole set of clothes in one tap from a fixed table of 30 sets — uniforms, gowns, kimono and hanfu, themed costumes and more — with a Random set button as well; locked or ignored cells are left untouched. The library adds 51 clothing words: gloves, ties and scarves, capes and capes with fur trim, cut-out and torn tops, Santa hat, Christmas and Halloween costumes, little black dress, cocktail dress, furisode, maiko, valkyrie, armour, racing suit, backless sweater, babydoll nightdress, bunny suit, racing girl, gothic lolita and blazer school uniform. Story: each main-scene group starts a new paragraph; in one-man-two-women acts the two women are called the first and second woman, and the oral detail acts now reach that cast too; the look list offers only the four tiers; phrases such as 低头含住 now carry their object; three detail lines that drowned out voices are gone. Fixes: throat clench requires an oral act, downward dog, wheelbarrow, bulldog and leapfrog poses are drawn in solo scenes too, a pinned wrist counts as an occupied hand, a raincoat no longer counts as outerwear so no tidy-clothes line appears with it, and an exclude rule that could never match is gone. Story poses and acts now pair by condition: each pose declares its facing, posture, whether the hands are free and its own kind of play, while each act states only what it needs, so a new pose needs no act edits; special-play poses (breastjob, 69, footjob, thigh grinding, shared toy, pillow riding, sandwich) and two two-woman poses gain their facing and posture, and 23 solo and shared poses gain a front facing, and the last 5 poses gain a hand state; acts that do not fit are no longer highlighted or auto-paired in the pose panel; wardrobe states are checked against what is actually worn, so a state that says nothing is on or no bra is worn never comes with it worn, a line that leaves only one item appears only when that item is worn, outfits that already include socks or shoes get no second pair, and every opening state and undressing line carries a tier. Repeated clitoral-play acts are down to six, seven near-duplicate poses are merged, the change-position act is gone, a batch of mismatched pairs is corrected (lifting her up and carrying her no longer pairs with the wall or the lunge stance, oral acts no longer pair with lying flat or braced on the bed, the anal group no longer pairs with lying on her back with legs apart, and her legs locked around his waist no longer pairs with sitting with her back turned), and the first-woman uses her mouth and fingers act now has the second woman use her fingers. The mid-way text no longer writes an empty undressing: a scene that opens fully nude never says fully stripped or completely naked, only underwear and panties left needs both actually worn, a damp patch on the panties shows when the opening clothes are tidy or soaked but not half off, and thrusting gently after climax no longer appears in the solo cast. The built-in word library is upgraded and existing installs refresh automatically on first launch while keeping custom words.
- **0.9.8.8382.677 (vc 556)**: the Tag Composer adds a Body reactions category (11 words covering abdomen, thighs, hips, breathing and throat); leg reactions stay out of shots that crop the legs and words that need a man stay out when no man is in frame; breast shape gains 4 movement words read after the cup size; expressions gain 7 words, fluids 8, skin moisture 1 and camera angles 3; poses gain downward dog, wheelbarrow, bulldog and frog rear-entry variants that only appear with penetrating acts, and acts gain 6 oral detail acts. The Tag Composer and the Story Composer each gain 8 scenes: wine cellar, observatory, camper van, Ferris wheel cabin, waterfall cave, treehouse, lighthouse and rooftop hot tub; the Story Composer also gains 3 rear-entry variant poses and 5 oral detail acts. The built-in word library is upgraded and existing installs refresh automatically on first launch while keeping custom words.
- **0.9.8.8382.676 (vc 555)**: the prompt optimizer adds a built-in Creative template with expressive ideation, fast single-step generation and physical conflict pruning; selecting it adds a Novelty toggle that keeps the model from repeating recent ideas; the optimizer sheet gains a template switcher chip at the top, each custom template row gains an Activate button, and the change report can be viewed full screen and copied in one tap; the reference image picker opens fully expanded so the bottom action bar is no longer cut off. The composer's one-man-two-women and one-man-three-women presets now describe exactly the number of people selected, with no extra woman: when an action phrase already names two or three women, the remaining descriptions continue with "one of them is..." instead of introducing another woman; three-woman action phrases appear only from one man and three women upward, and the two-faces action no longer appears with one man and one woman. The built-in word library is upgraded and existing installs refresh automatically on first launch while keeping custom words. The four base look descriptions in the Tag Composer (photoreal, Japanese anime, 3D donghua, next-gen CG) are rewritten to describe only the look itself, no longer fixing film grain, cinematic framing, subject matter or lighting; 日式动漫 is renamed 日系动漫, and 韩漫彩稿 and 韩系成熟厚涂 move into the anime and illustration group.
- **0.9.8.8382.675 (vc 553)**: option values in Advanced settings now carry their own name — the closed field shows the name alone, the menu puts the name on top and the server's raw value below in small grey type, and the value written back is still the raw one, so the setting is readable and still matches the workflow; all 19 RTX quality values have a name of their own; RTX super resolution gains an Image encoding field choosing between 8-bit and 10-bit; sparse attention gains a Sparse threshold τ field, shown only while sparsifying online attention is the chosen method, with the keep percentage taking its place for the other two methods, both editable and neither rewritten when the method changes; denoise and deblur quality add a line saying the scale factor does not apply. Two fixes: sparse attention mode was a text box and is now a picker, and the sampler list was missing 6 entries and now matches the server (45).
- **0.9.8.8382.673 (vc 552)**: the Custom cell on the second-pass card is no longer clipped — with five equal cells the three characters lost their last stroke, so that cell is now half a cell wider while font size and cell count stay put; the burst workspace's three second-pass rows now use the main screen's chips and wording, cells carrying only the number, each row ending in Custom and opening the same number dialog; a question mark beside RTX upscale factor opens a note on what the setting does, which pass it upscales, how to pick the factor and where the quality cell lives, ending with the RTX requirement; in the burst workspace unsubmitted drafts now sit above submitted tasks so a new project needs no scrolling, and submitted tasks fold away with the count on their header row. Also fixed: cells in Advanced settings that are normally pickers no longer turn into text boxes. Whether a cell offered a menu used to depend entirely on the server option list arriving that time, and a miss silently became free text; a miss now falls back to the copy saved on the phone, sampler and scheduler fall back to the built-in lists, and when nothing has ever arrived the section says so at the top. Unit tests green; the tag and story libraries are unchanged.
- **0.9.8.8382.672 (vc 551)**: uploaded reference images can be viewed full screen, on both the H3 screen and the burst workspace. Long press any image, tap the magnifier in its corner, or select it and tap View — all three open the same viewer, paging in submit order from the image tapped, with pinch zoom and pan. Asset viewing keeps Download as its only action — a reference image belongs to no generation job, so share, use as source, details and delete are not shown; delete would otherwise have removed every result of the same job. The magnifier in a tile's corner lines up with the P badge in the opposite corner. First frame, last frame, references, burst public assets and segment assets all support it; the tail cell is not part of a segment's paging, being carried over from the previous segment rather than owned by this one. Long pressing a tile gives a short haptic tick so a finger lifted early does not read as no response. A one-time light hint appears the first time an image is actually present and is dismissed with Got it, shared between the main screen and the burst editor rather than shown twice. A local preview is kept, so images still open when the server is offline. The action row grows to six buttons and keeps the main screen's layout: equal widths, one size down, so two-character labels are never clipped. Unit tests green; the tag and story libraries are unchanged.
- **0.9.8.8382.671 (vc 550)**: burst mode picks assets from the same sheet as the H3 screen — all assets, ComfyUI assets, extracted frames and past generations in one grid, with from-device as the first tile; adding a public asset, adding a reference to a segment and replacing a single cell all open that sheet, and a server asset or gallery item is copied into the project on pick instead of being saved to the phone first. Reference images support multi-select on both the H3 screen and the burst workspace: the cap follows the free slots left (occupied cells, cells set to not submit and the cell reserved for the continuation tail frame are excluded), picks fill empty cells from the front, and unreadable images are counted in a separate line. The frame interpolation GPU requirement is a parenthesised phrase on the same line as its title, on both screens, and the second-pass note is gone.
- **0.9.8.8382.666 (vc 535)**: tap a burst card's live preview to zoom in, with a zoom badge on the thumbnail, and the H3 page's preview thumbnail opens the same way and names the chain and segment; the queue sheet lists a burst chain's jobs in their own "Burst tasks" group instead of as another client's work; Pause says the current segment finishes first and a paused chain reports the segments done, while Stop asks whether to wait for the current segment or stop now; the size dialog is redesigned with the current size and shape at the top, six common sizes one tap away and a reset at the top right, aspect ratios extend to eight with 21:9, and the dialog gains a fixed width / fixed height base, a width-height swap and a ratio lock; toy props follow the main act; burst preview thumbnails play animated images and short videos; "Clean up" in the plugin panel asks first and says which records are kept and that video files are untouched; fixed burst tasks showing no sampling preview (submissions carried neither the small VAE decoder nor the frame count and rate, and each segment went in under the plugin's fixed id, so the server dropped every step's progress and preview), cards drawing only a static bitmap and going blank on an animated image or short video, a first submission dropping the sampling preview node while the node list was still downloading, preview frames without a prompt id covering the picture that had just arrived, and every button on a burst task but Copy failing after the plugin's records were cleaned up
- **0.9.8.8382.665 (vc 532)**: face-detail temperament words (pale beauty with dark circles, dewy eyes with slightly parted lips, sculpted contours, refined features, round face with a cold gaze, plain fair skin, a faint dimple when smiling, baby face) now close the person sentence instead of gluing onto "girl"; outfit, socks and shoes in story composer no longer follow the world's era, so ancient, palace, wuxia, republic and cultivation worlds keep a full set of choices; seven antique socks and eight antique shoes joined the story catalog; scene groups split finer — public places separate into lobby, venue, restroom, fitting room and locker room, vehicles into carts and cabins, baths into ancient bathing places, outdoors into camping, rooms into ancient rooms; "waiting for the elevator" left the daily pool so an internet cafe room no longer pairs with elevator or storage-room routines; "changing bedsheets" and "robe" now reference scene groups that exist
- **0.9.8.8382.663 (vc 531)**: the tag composer now opens a woman's sentence with "she is a", putting the article against her noun and the makeup and appearance details after it; solo, two-person and group scenes all start the same way, so a solo scene no longer describes her without a subject; a second woman reads "another woman is a"; clothing splits into four semicolon-separated segments for worn items, wear state, accessories and held items
- **0.9.8.8382.662 (vc 530)**: the written last-frame declaration is now per segment, switched next to the transition mode and off by default; it is skipped when the prompt already states the tail frame, on the first segment, for a tail-frame-only segment, and without a tail-frame transition, with the switch greyed out and the reason shown; the question mark next to the switch and the one on the H3 workbench both spell out which line is added, what it means and where it lands; the declaration states the tail frame is the exact first frame of the opening shot, listing the composition, camera perspective, subject placement, pose, lighting and scene state to keep, and points at "[Shot 1]" when the body uses that label; it lands at the end of the subject definitions, at the top only when there is none; reference cells keep the P number at the top left and the tail cell moves its mark to the bottom right; a segment's duration, transition and declaration fit two rows, labels and the switch on the first and the inputs on the second; the burst workspace header shares the page background and its task manager button is a filled light blue; open choices carry a line of explanation under the name and long names can be dragged sideways to read in full; fixed the white status bar icons full-screen windows kept on a light screen, the extra "[video continuation]" marker on a structured summary, the English declaration on a Chinese interface with an empty prompt, the two lines left behind after switching off, and long names cut to an ellipsis
- **0.9.8.8382.658 (vc 526)**: the optimiser result now has its own change-report box under it, listing each dropped conflict and each merge, at most six rows per kind with the rest folded into "N more", while copy and apply still take only the prompt body; when the active template has no report section the box says so instead of looking like the model forgot; the built-in templates used to demand the prompt alone and a mandatory report at the same time, which is why the report often never appeared, and now ask for the report in a fixed shape after the body; a report written early in the stream could slip into the result body and be submitted with it, and is now cut during parsing; a report written after the prompt tag used to be dropped whole, so it is now split off before unwrapping, and a fenced report is no longer taken for the body
- **0.9.8.8382.657 (vc 525)**: burst tasks now time queueing and generating apart, so a long wait no longer counts as a long segment; the result-actions button moved to the top left of the preview, level with the hide button, and its menu now opens downward; the queue sheet checks with the server while open, so a task cancelled or timed out there stops showing as running and is marked unknown once it drifts; the status lamp popover gained memory and GPU readings (plugin 1.3.8+), with a settings page for which readings to show and how often to refresh; one message bar for every window, lifted to the measured top of each page's input area so it never covers the prompt box or the generate button, at 16sp; the result-actions button moved to the top left of the preview, level with the hide button, with its menu opening downward; the burst queue fallback can be 2 / 6 / 12 / 24 hours or unlimited
- **0.9.8.8382.656 (vc 523)**: two new ErosMax two-pass templates (reference to video, first and last frame); built-in workflows no longer preselect a LoRA file and the two 4-step templates default to 8 steps; a restore action at the bottom of the page brings back the built-in parameters while leaving the prompt and media alone; fixed an ImageResizeKJv2 error when a frame was picked in the frame workflows
- **0.9.8.8382.655 (vc 522)**: added LoRA trigger words support, automatically prepending to prompt start; trigger multi-select chips and long-press copy; merged H3 import options; expanded built-in reference template to 9 slots

See [CHANGELOG.md](CHANGELOG.md) for what changed in each version.

## Licence and credits

Built on [ComfyChair](https://github.com/legal-hkr/comfychair), released under GPL-3.0.

ComfyUI remains the property of its respective owners. This is an independent community project with no affiliation with or endorsement by the ComfyUI team.
