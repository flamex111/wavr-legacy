/**
 * wavr's mark: the gold serif "w" of Krishna's wavrmark
 * (desktop icons/1-wavrmark.png), drawn as text so it stays crisp at
 * sidebar size and follows the current text colour.
 */
export function LogoMark({ size = 20, className }: { size?: number; className?: string }) {
  return (
    <span
      aria-hidden="true"
      className={className}
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        justifyContent: 'center',
        width: size,
        height: size,
        fontFamily: "'Newsreader', Georgia, 'Times New Roman', serif",
        fontStyle: 'italic',
        fontWeight: 600,
        fontSize: size * 1.05,
        lineHeight: 1,
      }}
    >
      w
    </span>
  );
}
