import { useState } from 'react'
import { useAsync } from '../hooks/useAsync'
import { getCourtWeather } from '../services/weatherService'
import { fmtDate, fmtTime, fmtTimeRange } from '../utils/format'
import Icon from './Icon'
import Skeleton from './Skeleton'

const RAINY = (b) => b.rain_chance >= 60 || b.rain_mm >= 1
const cap = (s) => (s ? s[0].toUpperCase() + s.slice(1) : '')

/**
 * Weather for an outdoor court at the playing date and time (FR-036 – FR-040).
 *   courtId, date ('YYYY-MM-DD'), time ('HH:mm[:ss]', optional), indoor · compact: one line for dashboards.
 * Full: the 3-hour block covering the time (icon, temperature, condition, feels like), four stats, a rain warning,
 * the rest of that day on request, and the OpenWeather credit. Indoor courts and unavailable forecasts get a short
 * message in a box of the same height, so the layout doesn't jump.
 */
export default function WeatherCard({ courtId, date, time, indoor, compact }) {
  const q = useAsync(() => (indoor ? Promise.resolve({ status: 'INDOOR' }) : getCourtWeather(courtId, { date, time })), [courtId, date, time, indoor])

  if (q.status === 'loading') return compact ? <Skeleton height={20} width="70%" radius={6} /> : <Skeleton height={132} radius={12} />
  const w = q.status === 'ready' ? q.data : { status: 'UNAVAILABLE', message: 'Weather forecast isn’t available right now. Check a weather app before you go.' }

  if (w.status === 'INDOOR') {
    return compact ? null : <p className="weather-note"><Icon name="building" size={18} /><span>Indoor court. Weather won’t affect play.</span></p>
  }
  if (w.status !== 'OK') {
    return compact
      ? <p className="weather-line xsmall muted" role="status"><Icon name="cloud" size={16} /><span>{w.message}</span></p>
      : <p className="weather-note weather-note-box" role="status"><Icon name="cloud" size={20} /><span>{w.message}</span></p>
  }

  const f = w.forecast
  if (compact) {
    return (
      <p className="weather-line xsmall" title={`Forecast for ${fmtTimeRange(f.from, f.to)}`}>
        <WeatherIcon icon={f.icon} alt={f.description} size={28} />
        <span><b>{Math.round(f.temperature_c)}°C</b> · {cap(f.description)} · {f.rain_chance}% rain</span>
      </p>
    )
  }
  return <Full w={w} />
}

function Full({ w }) {
  const f = w.forecast
  const [showDay, setShowDay] = useState(false)
  const id = `wx-day-${f.date}`
  return (
    <div className="weather">
      <div className="weather-now">
        <WeatherIcon icon={f.icon} alt={f.description} size={56} />
        <div className="min0">
          <p className="weather-temp">{Math.round(f.temperature_c)}°<span>C</span></p>
          <p className="small weather-cond"><b>{cap(f.description)}</b> · feels like {Math.round(f.feels_like_c)}°</p>
          <p className="xsmall muted">{fmtTimeRange(f.from, f.to)}{w.time ? ` · your time ${fmtTime(w.time)}` : ''}</p>
        </div>
      </div>

      <dl className="weather-stats">
        <Stat icon="umbrella" label="Chance of rain" value={`${f.rain_chance}%`} />
        <Stat icon="droplet" label="Rainfall" value={f.rain_mm ? `${f.rain_mm} mm` : '0 mm'} />
        <Stat icon="wind" label="Wind" value={`${f.wind_kph} km/h`} />
        <Stat icon="thermometer" label="Humidity" value={`${f.humidity}%`} />
      </dl>

      {RAINY(f) && (
        <p className="weather-warn" role="note"><Icon name="umbrella" size={16} /><span>Rain likely around your playing time. Bring cover or check again before you go.</span></p>
      )}

      {w.day.length > 1 && (
        <div className="weather-more">
          <button type="button" className="weather-toggle" aria-expanded={showDay} aria-controls={id} onClick={() => setShowDay((s) => !s)}>
            <span>{showDay ? 'Hide' : 'Show'} the rest of {fmtDate(f.date)}</span>
            <Icon name="chevronDown" size={18} />
          </button>
          {showDay && (
            <ul className="plain weather-day" id={id} aria-label={`Forecast for ${fmtDate(f.date)}, every 3 hours`}>
              {w.day.map((b) => (
                <li key={b.from} className={b.from === f.from ? 'on' : undefined} aria-current={b.from === f.from ? 'time' : undefined}>
                  <span className="xsmall">{fmtTime(b.from)}</span>
                  <WeatherIcon icon={b.icon} alt={b.description} size={32} />
                  <b className="small">{Math.round(b.temperature_c)}°</b>
                  <span className={'xsmall' + (RAINY(b) ? ' rain-text' : ' muted')}>{b.rain_chance}%</span>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      {w.approximate_location && <p className="xsmall approx-tag">The facility’s map position is approximate, so this forecast is for the general area.</p>}
      <p className="weather-credit">Weather data: <a href="https://openweathermap.org/" target="_blank" rel="noopener noreferrer">OpenWeather</a></p>
    </div>
  )
}

function Stat({ icon, label, value }) {
  return (
    <div className="weather-stat">
      <Icon name={icon} size={16} />
      <dt>{label}</dt>
      <dd>{value}</dd>
    </div>
  )
}

/** OpenWeatherMap condition icon; hidden if it can't load (the text still says the condition). */
function WeatherIcon({ icon, alt, size }) {
  const [ok, setOk] = useState(true)
  if (!icon || !ok) return null
  return <img className="weather-icon" src={`https://openweathermap.org/img/wn/${icon}@2x.png`} alt={cap(alt)} width={size} height={size} onError={() => setOk(false)} />
}
