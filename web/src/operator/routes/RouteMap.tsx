import 'leaflet/dist/leaflet.css'
import { type LatLngTuple, divIcon } from 'leaflet'
import { MapContainer, Marker, Polyline, TileLayer } from 'react-leaflet'
import type { DayRoutes, RouteStop } from '../../api/types'

const STYLE = 'flex! items-center justify-center border-2 border-white text-xs font-semibold shadow'
const COLORS = {
  warehouse: 'bg-ink text-white',
  open: 'rounded-full bg-brand text-white',
  urgent: 'rounded-full bg-danger text-white',
  finished: 'rounded-full bg-muted text-white',
}

interface Props {
  start: DayRoutes['start']
  stops: RouteStop[]
}

/** The stops with their numbers, and straight lines between them. The ROS does not know the roads either. */
export function RouteMap({ start, stops }: Props) {
  const warehouse: LatLngTuple = [start.latitude, start.longitude]
  const places = stops.map((stop): LatLngTuple => [stop.latitude, stop.longitude])
  const line = [warehouse, ...places]

  return (
    <MapContainer
      // A map fits its content only at the beginning. So a changed route gets a new map.
      key={stops.map((stop) => stop.orderId).join()}
      bounds={line}
      boundsOptions={{ padding: [30, 30], maxZoom: 14 }}
      className="isolate h-80 rounded-md border border-line"
    >
      <TileLayer
        url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
      />
      <Polyline positions={line} pathOptions={{ color: '#0f4c43', weight: 3, opacity: 0.7 }} />
      <Marker position={warehouse} icon={icon('W', COLORS.warehouse)} title="Warehouse" keyboard={false} />
      {stops.map((stop, index) => (
        <Marker
          key={stop.orderId}
          position={[stop.latitude, stop.longitude]}
          icon={icon(String(index + 1), colorOf(stop))}
          title={stop.orderNumber}
          // The list beside the map has the same stops, and it works with the keyboard.
          keyboard={false}
        />
      ))}
    </MapContainer>
  )
}

function icon(text: string, color: string) {
  return divIcon({ html: text, className: `${STYLE} ${color}`, iconSize: [26, 26] })
}

function colorOf(stop: RouteStop): string {
  if (stop.finishedAt) {
    return COLORS.finished
  }
  return stop.priority === 'HIGH' ? COLORS.urgent : COLORS.open
}
