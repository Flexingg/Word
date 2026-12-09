/** Browser file helpers for the Markdown import and export. */

/** Reads a text file chosen in a file input (UTF-8). */
export const readTextFile = (file: File): Promise<string> => file.text();

/** Downloads `text` as a file (a temporary link; nothing is uploaded). */
export function downloadText(name: string, text: string, type = 'text/markdown;charset=utf-8'): void {
  const url = URL.createObjectURL(new Blob([text], { type }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
