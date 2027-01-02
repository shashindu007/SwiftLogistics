import { TextField } from '../ui/TextField'

interface Props {
  nameLabel: string
  /** The errors of the server, for example { email: "must be a valid email" }. */
  errors: Record<string, string>
  /** The browser helps only with the own login, and not with the account of another person. */
  own: boolean
}

/** The fields of a new account. {@link readAccount} reads them. */
export function AccountFields({ nameLabel, errors, own }: Props) {
  return (
    <>
      <TextField label={nameLabel} name="name" autoComplete={own ? 'organization' : 'off'} maxLength={100} required
        error={errors.name} />
      <TextField label="Email" name="email" type="email" autoComplete={own ? 'username' : 'off'} maxLength={254} required
        error={errors.email} />
      <TextField label="Password" name="password" type="password" autoComplete="new-password" minLength={10} required
        hint="At least 10 characters" error={errors.password} />
    </>
  )
}
