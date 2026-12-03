// Sport helpers shared by court pages.

const ICONS = { Basketball: 'basketball', Volleyball: 'volleyball', Tennis: 'tennis', Pickleball: 'tennis', Badminton: 'shuttlecock' }

/** Icon name for a sport (court photo placeholders, info cards). */
export const sportIcon = (sport) => ICONS[sport] ?? 'grid'
