// asha-forms.json lives once, in the Android assets. Docker copies it next to the web app (/app/asha-forms.json).
import { existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const docker = fileURLToPath(new URL('../asha-forms.json', import.meta.url));
export const formsPath = existsSync(docker) ? docker : fileURLToPath(new URL('../../app/src/main/assets/asha-forms.json', import.meta.url));
