// Długie hashe i adresy: zawijają się na telefonie zamiast rozpychać stronę.
export function Mono({ children }: { children: string }) {
  return <code className="font-mono text-[13px] break-all">{children}</code>
}
