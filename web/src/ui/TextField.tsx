import {
  type InputHTMLAttributes,
  type ReactNode,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
  useId,
} from 'react'

interface Texts {
  label: string
  hint?: string
  /** The error of the server for this field. */
  error?: string
}

/** An input with its label. The error stands directly below it. */
export function TextField({ label, hint, error, ...rest }: Texts & InputHTMLAttributes<HTMLInputElement>) {
  const id = useId()
  return (
    <Frame id={id} label={label} hint={hint} error={error}>
      <input {...rest} {...linkToTexts(id, hint, error)} />
    </Frame>
  )
}

/** The same with more than one line. */
export function TextArea({ label, hint, error, ...rest }: Texts & TextareaHTMLAttributes<HTMLTextAreaElement>) {
  const id = useId()
  return (
    <Frame id={id} label={label} hint={hint} error={error}>
      <textarea rows={3} {...rest} {...linkToTexts(id, hint, error)} />
    </Frame>
  )
}

/** A list to choose from. The children are the options. */
export function SelectField({ label, hint, error, children, ...rest }: Texts & SelectHTMLAttributes<HTMLSelectElement>) {
  const id = useId()
  return (
    <Frame id={id} label={label} hint={hint} error={error}>
      <select {...rest} {...linkToTexts(id, hint, error)}>
        {children}
      </select>
    </Frame>
  )
}

/** With these ids, a screen reader also reads the error. */
function linkToTexts(id: string, hint?: string, error?: string) {
  return {
    id,
    'aria-invalid': Boolean(error),
    'aria-describedby': error || hint ? `${id}-text` : undefined,
    className: `mt-1 block w-full rounded-md border bg-white px-3 py-2 ${error ? 'border-danger' : 'border-line'}`,
  }
}

function Frame({ id, label, hint, error, children }: Texts & { id: string; children: ReactNode }) {
  return (
    <div>
      <label htmlFor={id} className="text-sm font-medium">
        {label}
      </label>
      {children}
      {(error || hint) && (
        <p id={`${id}-text`} className={`mt-1 text-sm ${error ? 'text-danger' : 'text-muted'}`}>
          {error ?? hint}
        </p>
      )}
    </div>
  )
}
