# contactsheet

`contactsheet` prepares the images of a web shop. It runs on the shop's Linux build machines and calls the image
converter `pixelforge`.

Each build job sets `HOME` to `{{job_folder}}`, a scratch folder that is empty when the job starts, so that no job reads
what another one wrote.

`tools/doctor.py` checks a build machine. Read `docs/pixelforge-notes.md` before you change how it finds files.
