// Długie hashe i adresy: zawijają się na telefonie zamiast rozpychać stronę.
export function Mono({ children }: { children: string }) {
  return <code className="font-mono text-[12.5px] break-all text-ink/75">{children}</code>
}
